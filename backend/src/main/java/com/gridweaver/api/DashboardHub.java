package com.gridweaver.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gridweaver.audit.AuditLog;
import com.gridweaver.config.GridProperties;
import com.gridweaver.grid.GridEngine;
import com.gridweaver.grid.TickResult;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.GridNode;
import com.gridweaver.model.NodeType;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Owns the engine tick loop and fans results out to dashboards over WebSocket (/ws/dashboard).
 *
 * <p>Protocol: a new client first receives one {@code snapshot} (all nodes), afterwards one
 * {@code delta} per tick carrying only changed nodes plus the small zone/flow/metrics block, which
 * doubles as a heartbeat. Nodes are compact arrays:
 * {@code [id, type(S|B|C), zone, lat, lon, state, valueKw, soc, offline(0|1)]}.
 */
@Component
public class DashboardHub extends TextWebSocketHandler {

  private final GridEngine engine;
  private final AuditLog audit;
  private final IngestMetrics ingest;
  private final CommandRegistry commands;
  private final GridProperties props;
  private final ObjectMapper mapper = new ObjectMapper();

  private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
  private final Set<String> needsSnapshot = ConcurrentHashMap.newKeySet();
  private final ScheduledExecutorService ticker =
      Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "engine-tick"));

  private final long startedAt = System.currentTimeMillis();
  private long lastRateTs = System.currentTimeMillis();
  private long lastRateMsgs;
  private volatile double msgRate;
  private volatile long lastTickMicros;

  public DashboardHub(GridEngine engine, AuditLog audit, IngestMetrics ingest,
      CommandRegistry commands, GridProperties props) {
    this.engine = engine;
    this.audit = audit;
    this.ingest = ingest;
    this.commands = commands;
    this.props = props;
  }

  @PostConstruct
  void startTicker() {
    ticker.scheduleWithFixedDelay(this::safeTick, props.tickMs(), props.tickMs(), TimeUnit.MILLISECONDS);
  }

  @PreDestroy
  void stop() {
    ticker.shutdownNow();
  }

  // ------------------------------------------------------------------ sessions

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    sessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 << 20));
    needsSnapshot.add(session.getId());
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    sessions.remove(session.getId());
    needsSnapshot.remove(session.getId());
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    sessions.remove(session.getId());
    needsSnapshot.remove(session.getId());
  }

  public int clients() {
    return sessions.size();
  }

  // ------------------------------------------------------------------ tick

  private void safeTick() {
    try {
      tickOnce();
    } catch (Throwable t) {
      // never let the scheduler die; the next tick retries
      System.err.println("tick failed: " + t);
    }
  }

  void tickOnce() throws JsonProcessingException {
    TickResult r = engine.tick();
    lastTickMicros = r.tickMicros();
    updateRate();
    if (sessions.isEmpty()) {
      return;
    }

    List<String> snapshotIds = new ArrayList<>();
    for (String id : needsSnapshot) {
      if (needsSnapshot.remove(id)) {
        snapshotIds.add(id);
      }
    }

    if (!snapshotIds.isEmpty()) {
      String snap = mapper.writeValueAsString(snapshotMessage(r));
      for (String id : snapshotIds) {
        send(id, snap);
      }
    }
    String delta = mapper.writeValueAsString(deltaMessage(r));
    for (String id : sessions.keySet()) {
      if (!snapshotIds.contains(id)) {
        send(id, delta);
      }
    }
  }

  private void send(String id, String json) {
    WebSocketSession s = sessions.get(id);
    if (s == null) {
      return;
    }
    try {
      s.sendMessage(new TextMessage(json));
    } catch (IOException | RuntimeException e) {
      sessions.remove(id);
      try {
        s.close(CloseStatus.SESSION_NOT_RELIABLE);
      } catch (IOException ignored) {
        // already gone
      }
    }
  }

  // ------------------------------------------------------------------ messages

  private Map<String, Object> deltaMessage(TickResult r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("type", "delta");
    m.put("ts", r.ts());
    List<Object> nodes = new ArrayList<>(r.changedNodes().size());
    for (GridNode n : r.changedNodes()) {
      nodes.add(tuple(n));
    }
    m.put("nodes", nodes);
    m.put("zones", r.zones());
    m.put("flows", r.flows());
    m.put("audit", r.auditEvents());
    m.put("metrics", metrics());
    return m;
  }

  private Map<String, Object> snapshotMessage(TickResult r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("type", "snapshot");
    m.put("ts", r.ts());
    Collection<GridNode> all = engine.allNodes();
    List<Object> nodes = new ArrayList<>(all.size());
    for (GridNode n : all) {
      nodes.add(tuple(n));
    }
    m.put("nodes", nodes);
    m.put("zones", r.zones());
    m.put("flows", r.flows());
    List<AuditEvent> recent = audit.recent(300, null, null);
    java.util.Collections.reverse(recent);
    m.put("audit", recent);
    m.put("metrics", metrics());
    return m;
  }

  static List<Object> tuple(GridNode n) {
    double value = switch (n.type()) {
      case SOLAR -> n.outputKw();
      case CONSUMER -> n.consumptionKw();
      case BATTERY -> n.ratedKw();
    };
    String state = n.type() == NodeType.BATTERY ? n.state().name() : "";
    List<Object> t = new ArrayList<>(9);
    t.add(n.id());
    t.add(n.type().code());
    t.add(n.zone());
    t.add(Math.round(n.lat() * 100000.0) / 100000.0);
    t.add(Math.round(n.lon() * 100000.0) / 100000.0);
    t.add(state);
    t.add(Math.round(value * 100.0) / 100.0);
    t.add(Math.round(n.soc() * 10.0) / 10.0);
    t.add(n.offline() ? 1 : 0);
    return t;
  }

  // ------------------------------------------------------------------ metrics

  private void updateRate() {
    long now = System.currentTimeMillis();
    long msgs = engine.processed();
    if (now - lastRateTs >= 1000) {
      msgRate = (msgs - lastRateMsgs) * 1000.0 / (now - lastRateTs);
      lastRateMsgs = msgs;
      lastRateTs = now;
    }
  }

  public Map<String, Object> metrics() {
    Runtime rt = Runtime.getRuntime();
    Map<String, Object> m = new LinkedHashMap<>(ingest.snapshot());
    m.put("engineProcessed", engine.processed());
    m.put("engineRatePerSec", Math.round(msgRate));
    m.put("transitions", engine.transitionCount());
    m.put("nodes", engine.nodeCount());
    m.put("deviceChannels", commands.size());
    m.put("tickMicros", lastTickMicros);
    m.put("pendingDirty", engine.pendingDirty());
    m.put("dashboards", sessions.size());
    m.put("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) >> 20);
    m.put("jvmThreads", ManagementFactory.getThreadMXBean().getThreadCount());
    m.put("virtualThreads", props.virtualThreads());
    m.put("kafka", props.kafka().enabled());
    m.put("uptimeSec", (System.currentTimeMillis() - startedAt) / 1000);
    return m;
  }
}
