package com.gridweaver.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.audit.AuditLog;
import com.gridweaver.grid.EngineConfig;
import com.gridweaver.grid.GridEngine;
import com.gridweaver.grid.TickResult;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TcpIngestServer;
import com.gridweaver.model.BatteryState;
import com.gridweaver.model.GridNode;
import com.gridweaver.model.NodeType;
import com.gridweaver.model.ZoneStats;
import com.gridweaver.sim.Simulator;
import com.gridweaver.statemachine.TableTransitioner;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Whole pipeline without Spring/Kafka: simulated devices over real TCP -> virtual-thread ingest ->
 * engine -> state machine transitions -> commands back to the devices.
 */
class StormEndToEndTest {

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static long batteriesIn(GridEngine engine, String zones, BatteryState s) {
    return engine.allNodes().stream()
        .filter(n -> n.type() == NodeType.BATTERY && zones.contains(n.zone()) && n.state() == s)
        .count();
  }

  private static long batteriesIn(GridEngine engine, String zones) {
    return engine.allNodes().stream()
        .filter(n -> n.type() == NodeType.BATTERY && zones.contains(n.zone())).count();
  }

  @Test
  void stormDrivesBatteriesToDischargeWithinASecondOrTwo() throws Exception {
    int nodes = 1800;
    IngestMetrics metrics = new IngestMetrics();
    AuditLog audit = new AuditLog(50_000);
    try (CommandRegistry commands = new CommandRegistry()) {
      GridEngine engine = new GridEngine(EngineConfig.defaults(), new TableTransitioner(), audit, commands);
      try (TcpIngestServer server = new TcpIngestServer(0, engine, metrics, commands, true, 30_000, 4096)) {
        // the simulator needs the real port, which is only known after start
        server.start();
        try (Simulator fleet = new Simulator(
            new Simulator.Config("127.0.0.1", server.localPort(), nodes, 200, 6000, 60))) {
          fleet.start();

          AtomicReference<TickResult> last = new AtomicReference<>();
          Thread ticker = Thread.ofPlatform().daemon().start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
              last.set(engine.tick());
              sleep(100);
            }
          });

          long deadline = System.currentTimeMillis() + 20_000;
          while ((fleet.connected() < nodes || engine.nodeCount() < nodes)
              && System.currentTimeMillis() < deadline) {
            sleep(100);
          }
          assertEquals(nodes, fleet.connected(), "all devices connected");
          sleep(1500); // let every device report at least once under sunny conditions

          assertEquals(nodes, engine.nodeCount());
          assertEquals(0, batteriesIn(engine, "ABCDEF", BatteryState.DISCHARGING),
              "no discharge under normal load");
          for (ZoneStats z : last.get().zones()) {
            assertEquals("STABLE", z.status(), "zone " + z.zone() + " load " + z.effectiveLoadPct());
          }
          long abBatteries = batteriesIn(engine, "AB");
          assertTrue(abBatteries > 50, "batteries in storm zones: " + abBatteries);

          // ---- the storm: solar in zones A and B collapses by 90 %
          long t0 = System.nanoTime();
          fleet.storm("AB", 0.9);
          long deadline2 = t0 + 10_000_000_000L;
          while (batteriesIn(engine, "AB", BatteryState.DISCHARGING) < abBatteries
              && System.nanoTime() < deadline2) {
            sleep(10);
          }
          long reactMs = (System.nanoTime() - t0) / 1_000_000;
          System.out.println("STORM reaction: all " + abBatteries + " batteries in A/B discharging after "
              + reactMs + " ms");

          assertEquals(abBatteries, batteriesIn(engine, "AB", BatteryState.DISCHARGING));
          assertEquals(0, batteriesIn(engine, "CDEF", BatteryState.DISCHARGING),
              "healthy zones must not discharge");
          assertTrue(reactMs < 2500, "reaction took " + reactMs + " ms");

          // audit trail has one DISCHARGING transition per battery, with the triggering load
          long dischargeEvents = audit.recent(100_000, "TRANSITION", null).stream()
              .filter(e -> "DISCHARGING".equals(e.to()) && e.loadPct() > 80).count();
          assertTrue(dischargeEvents >= abBatteries, "audit events " + dischargeEvents);

          // devices really received the downlink command: their SoC starts falling
          sleep(2500);
          double socDrops = engine.allNodes().stream()
              .filter(n -> n.type() == NodeType.BATTERY && "AB".contains(n.zone()))
              .mapToDouble(GridNode::soc).average().orElse(100);
          assertTrue(socDrops < 90, "average SoC in A/B " + socDrops);

          // power rerouted from healthy zones into the stressed ones
          TickResult r = last.get();
          assertFalse(r.flows().isEmpty(), "regional transfers expected");
          assertTrue(r.flows().stream().allMatch(f -> "AB".contains(f.to()) && !"AB".contains(f.from())),
              "flows go healthy -> stormy: " + r.flows());

          // clearing the storm releases the batteries again
          fleet.clear();
          long deadline3 = System.currentTimeMillis() + 10_000;
          while (batteriesIn(engine, "AB", BatteryState.DISCHARGING) > 0
              && System.currentTimeMillis() < deadline3) {
            sleep(50);
          }
          assertEquals(0, batteriesIn(engine, "AB", BatteryState.DISCHARGING));
          ticker.interrupt();
        }
      }
    }
  }
}
