package com.gridweaver.grid;

import com.gridweaver.audit.AuditLog;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.TelemetrySink;
import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import com.gridweaver.model.GridNode;
import com.gridweaver.model.NodeType;
import com.gridweaver.model.PowerFlow;
import com.gridweaver.model.Telemetry;
import com.gridweaver.model.ZoneStats;
import com.gridweaver.statemachine.BatteryTransitioner;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;

/**
 * The state engine. {@link #accept} is called concurrently from any number of ingest threads;
 * {@link #tick} is called by a single scheduler thread and does the grid-wide work: stale
 * detection, zone aggregation, battery policy (through the state machine), regional balancing.
 */
public final class GridEngine implements TelemetrySink {

  private final EngineConfig cfg;
  private final BatteryTransitioner transitioner;
  private final AuditLog audit;
  private final CommandRegistry commands;
  private final LongSupplier clock;

  private final ConcurrentHashMap<String, GridNode> nodes = new ConcurrentHashMap<>(1 << 16);
  private final ConcurrentHashMap<String, GridNode> batteries = new ConcurrentHashMap<>();
  private final Set<String> dirty = ConcurrentHashMap.newKeySet();
  private final AtomicLong versions = new AtomicLong();
  private final LongAdder processed = new LongAdder();
  private final LongAdder transitions = new LongAdder();

  private volatile List<ZoneStats> lastZones = List.of();
  private volatile List<PowerFlow> lastFlows = List.of();
  private volatile Map<String, Double> lastFlowByPair = Map.of();
  private volatile long lastAuditIdSent;

  public GridEngine(EngineConfig cfg, BatteryTransitioner transitioner, AuditLog audit,
      CommandRegistry commands, LongSupplier clock) {
    this.cfg = cfg;
    this.transitioner = transitioner;
    this.audit = audit;
    this.commands = commands;
    this.clock = clock;
  }

  public GridEngine(EngineConfig cfg, BatteryTransitioner transitioner, AuditLog audit,
      CommandRegistry commands) {
    this(cfg, transitioner, audit, commands, System::currentTimeMillis);
  }

  // ---------------------------------------------------------------- ingest path

  @Override
  public void accept(Telemetry t) {
    GridNode node = nodes.computeIfAbsent(t.nodeId(), id -> {
      GridNode n = new GridNode(id, t.type());
      if (t.type() == NodeType.BATTERY) {
        batteries.put(id, n);
      }
      return n;
    });
    processed.increment();
    if (node.update(t, clock.getAsLong(), versions::incrementAndGet)) {
      dirty.add(node.id());
    }
    if (node.type() == NodeType.BATTERY) {
      handleBatteryFault(node, t.fault());
    }
  }

  private void handleBatteryFault(GridNode node, boolean faultReported) {
    BatteryState s = node.state();
    if (faultReported && s != BatteryState.FAULT) {
      transition(node, BatteryEvent.FAULT_DETECTED, 0, "device reported fault");
    } else if (!faultReported && s == BatteryState.FAULT) {
      transition(node, BatteryEvent.FAULT_CLEARED, 0, "device fault cleared");
    }
  }

  private void transition(GridNode node, BatteryEvent event, double loadPct, String reason) {
    synchronized (node) {
      BatteryState from = node.state();
      Optional<BatteryState> next = transitioner.fire(from, event);
      if (next.isEmpty() || next.get() == from) {
        return;
      }
      BatteryState to = next.get();
      node.setState(to, versions.incrementAndGet());
      dirty.add(node.id());
      transitions.increment();
      audit.record(AuditEvent.transition(
          node.id(), node.zone(), from, to, event, round1(loadPct), round1(node.soc()), reason));
      String cmd = switch (to) {
        case DISCHARGING -> "DISCHARGE";
        case CHARGING -> "CHARGE";
        case IDLE -> "IDLE";
        case FAULT -> "FAULT";
      };
      commands.send(node.id(), cmd);
    }
  }

  // ------------------------------------------------------------------ tick path

  public TickResult tick() {
    long t0 = System.nanoTime();
    long now = clock.getAsLong();

    for (GridNode n : nodes.values()) {
      if (!n.offline() && n.isStale(now, cfg.staleMs())) {
        n.markOffline(versions.incrementAndGet());
        dirty.add(n.id());
      }
    }

    // 1. baseline load (batteries excluded) drives the policy
    Collection<GridNode> all = nodes.values();
    Map<String, Double> baseline = ZoneAggregator.baselineLoad(all, cfg.feederKwPerConsumer());

    // 2. battery policy -> state machine events
    for (GridNode b : batteries.values()) {
      if (b.offline()) {
        continue;
      }
      double load = baseline.getOrDefault(b.zone(), 0.0);
      Optional<BatteryEvent> ev = BatteryPolicy.decide(b.state(), load, b.soc(), cfg.policy());
      if (ev.isPresent()) {
        transition(b, ev.get(), load, reasonFor(ev.get(), load));
      }
    }

    // 3. full zone stats with the new battery states, then regional balancing
    List<ZoneStats> zones = ZoneAggregator.compute(all, cfg.feederKwPerConsumer());
    List<PowerFlow> flows = RegionalBalancer.balance(zones, cfg.balancer());
    zones = RegionalBalancer.apply(zones, flows);
    auditFlowChanges(flows);
    lastZones = zones;
    lastFlows = flows;

    List<GridNode> changed = drainDirty(cfg.maxDeltaNodes());
    List<AuditEvent> newAudit = audit.since(lastAuditIdSent, 2000);
    if (!newAudit.isEmpty()) {
      lastAuditIdSent = newAudit.get(newAudit.size() - 1).id();
    }
    long micros = (System.nanoTime() - t0) / 1000;
    return new TickResult(now, zones, flows, changed, newAudit, nodes.size(), micros);
  }

  private String reasonFor(BatteryEvent e, double load) {
    return switch (e) {
      case START_DISCHARGE -> "grid_load " + round1(load) + "% > " + cfg.policy().dischargeAbove() + "%";
      case START_CHARGE -> "grid_load " + round1(load) + "% < " + cfg.policy().chargeBelow() + "%";
      case GO_IDLE -> "load/SoC back inside band (" + round1(load) + "%)";
      default -> e.name();
    };
  }

  private void auditFlowChanges(List<PowerFlow> flows) {
    Map<String, Double> now = new HashMap<>();
    for (PowerFlow f : flows) {
      now.put(f.from() + ">" + f.to(), f.kw());
    }
    Map<String, Double> before = lastFlowByPair;
    for (Map.Entry<String, Double> e : now.entrySet()) {
      Double old = before.get(e.getKey());
      if (old == null || Math.abs(e.getValue() - old) > Math.max(10.0, old * 0.25)) {
        String[] z = e.getKey().split(">");
        audit.record(AuditEvent.balance(z[0], z[1], e.getValue(),
            "transfer " + e.getValue() + " kW from zone " + z[0] + " to zone " + z[1]));
      }
    }
    for (Map.Entry<String, Double> e : before.entrySet()) {
      if (!now.containsKey(e.getKey())) {
        String[] z = e.getKey().split(">");
        audit.record(AuditEvent.balance(z[0], z[1], 0,
            "transfer zone " + z[0] + " -> zone " + z[1] + " stopped"));
      }
    }
    lastFlowByPair = now;
  }

  private List<GridNode> drainDirty(int limit) {
    List<GridNode> out = new ArrayList<>();
    for (String id : dirty) {
      if (out.size() >= limit) {
        break;
      }
      if (dirty.remove(id)) {
        GridNode n = nodes.get(id);
        if (n != null) {
          out.add(n);
        }
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- read access

  public Collection<GridNode> allNodes() { return nodes.values(); }
  public GridNode node(String id) { return nodes.get(id); }
  public int nodeCount() { return nodes.size(); }
  public List<ZoneStats> zones() { return lastZones; }
  public List<PowerFlow> flows() { return lastFlows; }
  public long processed() { return processed.sum(); }
  public long transitionCount() { return transitions.sum(); }
  public int pendingDirty() { return dirty.size(); }
  public EngineConfig config() { return cfg; }

  private static double round1(double v) {
    return Math.round(v * 10.0) / 10.0;
  }
}
