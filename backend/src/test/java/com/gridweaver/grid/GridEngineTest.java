package com.gridweaver.grid;

import static com.gridweaver.TestSupport.battery;
import static com.gridweaver.TestSupport.consumer;
import static com.gridweaver.TestSupport.solar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.audit.AuditLog;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.BatteryState;
import com.gridweaver.model.PowerFlow;
import com.gridweaver.model.ZoneStats;
import com.gridweaver.statemachine.TableTransitioner;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GridEngineTest {

  private AtomicLong clock;
  private AuditLog audit;
  private CommandRegistry commands;
  private List<String> sentCommands;
  private GridEngine engine;

  @BeforeEach
  void setUp() {
    clock = new AtomicLong(1_000_000);
    audit = new AuditLog(10_000);
    commands = new CommandRegistry();
    sentCommands = new CopyOnWriteArrayList<>();
    engine = new GridEngine(EngineConfig.defaults(), new TableTransitioner(), audit, commands, clock::get);
  }

  private void connect(String nodeId) {
    commands.register(nodeId, line -> sentCommands.add(nodeId + ":" + line));
  }

  /** Zone with 10 consumers (15 kW), 5 solar nodes at the given kW each, 0..n batteries. */
  private void buildZone(String zone, double solarKwEach, int batteries) {
    for (int i = 0; i < 10; i++) {
      engine.accept(consumer(zone + "-c" + i, zone, 1.5));
    }
    for (int i = 0; i < 5; i++) {
      engine.accept(solar(zone + "-s" + i, zone, solarKwEach));
    }
    for (int i = 0; i < batteries; i++) {
      connect(zone + "-b" + i);
      engine.accept(battery(zone + "-b" + i, zone, 80, false));
    }
  }

  private void setSolar(String zone, double kw) {
    for (int i = 0; i < 5; i++) {
      engine.accept(solar(zone + "-s" + i, zone, kw));
    }
  }

  private ZoneStats zone(TickResult r, String z) {
    return r.zones().stream().filter(s -> s.zone().equals(z)).findFirst().orElseThrow();
  }

  private BatteryState state(String id) {
    return engine.node(id).state();
  }

  @Test
  void normalLoadLeavesBatteriesIdle() {
    buildZone("A", 3.0, 2); // supply 15 + 6 = 21 vs demand 15 -> 71%
    TickResult r = engine.tick();
    assertEquals(71.4, zone(r, "A").loadPct(), 0.1);
    assertEquals(BatteryState.IDLE, state("A-b0"));
    assertEquals(0, engine.transitionCount());
  }

  @Test
  void stormTriggersDischargeAndAuditAndDeviceCommand() {
    buildZone("A", 3.0, 2);
    engine.tick();

    setSolar("A", 0.3); // 15 -> 1.5 kW: baseline load 200%
    TickResult r = engine.tick();

    assertEquals(BatteryState.DISCHARGING, state("A-b0"));
    assertEquals(BatteryState.DISCHARGING, state("A-b1"));
    assertEquals(2, zone(r, "A").discharging());
    assertEquals(10.0, zone(r, "A").batteryDischargeKw(), 1e-9);

    List<AuditEvent> tr = audit.recent(100, "TRANSITION", null);
    assertEquals(2, tr.size());
    assertEquals("IDLE", tr.get(0).from());
    assertEquals("DISCHARGING", tr.get(0).to());
    assertTrue(tr.get(0).loadPct() > 80);

    awaitCommands(2);
    assertTrue(sentCommands.contains("A-b0:CMD,DISCHARGE"));
  }

  @Test
  void dischargeStopsWhenLoadRecoversBelowBand() throws Exception {
    buildZone("A", 3.0, 1);
    setSolar("A", 0.3);
    engine.tick();
    assertEquals(BatteryState.DISCHARGING, state("A-b0"));

    setSolar("A", 3.0); // 71%: still inside the 65..80 hysteresis band, keeps discharging
    engine.tick();
    assertEquals(BatteryState.DISCHARGING, state("A-b0"));

    setSolar("A", 4.0); // 58%: below the 65% stop threshold
    engine.tick();
    assertEquals(BatteryState.IDLE, state("A-b0"));
  }

  @Test
  void batteryDoesNotFlapInsideHysteresisBand() {
    buildZone("A", 3.0, 1);
    setSolar("A", 0.3);
    engine.tick();
    long before = engine.transitionCount();
    // baseline load ~ 72% : inside 65..80, must keep discharging
    setSolar("A", 2.8);
    engine.tick();
    assertEquals(BatteryState.DISCHARGING, state("A-b0"));
    assertEquals(before, engine.transitionCount());
  }

  @Test
  void faultFreezesBatteryUntilCleared() {
    buildZone("A", 3.0, 1);
    engine.accept(battery("A-b0", "A", 80, true));
    assertEquals(BatteryState.FAULT, state("A-b0"));

    setSolar("A", 0.3);
    TickResult r = engine.tick();
    assertEquals(BatteryState.FAULT, state("A-b0"), "faulted battery must not discharge");
    assertEquals(1, zone(r, "A").fault());

    engine.accept(battery("A-b0", "A", 80, false));
    assertEquals(BatteryState.IDLE, state("A-b0"));
    engine.tick();
    assertEquals(BatteryState.DISCHARGING, state("A-b0")); // storm still on
  }

  @Test
  void healthyZonePowersStressedZoneThroughRegionalTransfer() {
    buildZone("A", 3.0, 0);
    buildZone("B", 3.0, 0);
    for (int i = 0; i < 10; i++) { // make B generation-rich
      engine.accept(solar("B-extra" + i, "B", 3.0));
    }
    setSolar("A", 0.3); // A: supply 1.5 + 6 = 7.5 vs 15 -> 200%
    TickResult r = engine.tick();

    assertEquals(1, r.flows().size());
    PowerFlow f = r.flows().get(0);
    assertEquals("B", f.from());
    assertEquals("A", f.to());
    assertTrue(f.kw() > 9, "transfer " + f.kw());
    assertTrue(zone(r, "A").effectiveLoadPct() <= 86, "A load " + zone(r, "A").effectiveLoadPct());
    assertEquals(f.kw(), zone(r, "A").transferInKw(), 1e-9);

    List<AuditEvent> bal = audit.recent(10, "BALANCE", null);
    assertEquals(1, bal.size());
    engine.tick();
    assertEquals(1, audit.recent(10, "BALANCE", null).size(), "steady transfer must not spam the audit log");
  }

  @Test
  void silentNodesGoOfflineAndLeaveTheZoneTotals() {
    buildZone("A", 3.0, 0);
    TickResult before = engine.tick();
    assertEquals(15.0, zone(before, "A").solarKw(), 1e-9);

    clock.addAndGet(20_000); // beyond 15 s stale threshold; keep the consumers alive
    for (int i = 0; i < 10; i++) {
      engine.accept(consumer("A-c" + i, "A", 1.5));
    }
    TickResult after = engine.tick();
    assertEquals(0.0, zone(after, "A").solarKw(), 1e-9);
    assertTrue(engine.node("A-s0").offline());

    engine.accept(solar("A-s0", "A", 3.0)); // device returns
    assertFalse(engine.node("A-s0").offline());
  }

  @Test
  void deltaContainsOnlyChangedNodesAndIsDrained() {
    buildZone("A", 3.0, 0);
    TickResult first = engine.tick();
    assertEquals(15, first.changedNodes().size());

    TickResult idle = engine.tick();
    assertEquals(0, idle.changedNodes().size());

    engine.accept(solar("A-s0", "A", 0.5));
    TickResult one = engine.tick();
    assertEquals(1, one.changedNodes().size());
    assertEquals("A-s0", one.changedNodes().get(0).id());
  }

  @Test
  void noiseBelowThresholdDoesNotMarkNodesDirty() {
    buildZone("A", 3.0, 0);
    engine.tick();
    engine.accept(solar("A-s0", "A", 3.04));
    assertEquals(0, engine.tick().changedNodes().size());
  }

  @Test
  void deltaIsCappedPerTickAndRestCarriesOver() {
    EngineConfig capped = new EngineConfig(15_000, 0.6, 5, PolicyConfig.defaults(), BalancerConfig.defaults());
    GridEngine e = new GridEngine(capped, new TableTransitioner(), audit, commands, clock::get);
    for (int i = 0; i < 12; i++) {
      e.accept(solar("s" + i, "A", 3.0));
    }
    assertEquals(5, e.tick().changedNodes().size());
    assertEquals(5, e.tick().changedNodes().size());
    assertEquals(2, e.tick().changedNodes().size());
    assertEquals(0, e.tick().changedNodes().size());
  }

  @Test
  void concurrentIngestOf50kNodesLosesNothing() throws Exception {
    int n = 50_000;
    try (var exec = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < n; i++) {
        final int k = i;
        exec.submit(() -> engine.accept(solar("S" + k, "A", 3.0)));
      }
      exec.shutdown();
      assertTrue(exec.awaitTermination(30, TimeUnit.SECONDS));
    }
    assertEquals(n, engine.nodeCount());
    assertEquals(n, engine.processed());
    TickResult r = engine.tick();
    assertEquals(n, r.totalNodes());
    assertEquals(150_000.0, zone(r, "A").solarKw(), 1e-6);
  }

  private void awaitCommands(int n) {
    long end = System.currentTimeMillis() + 3000;
    while (sentCommands.size() < n && System.currentTimeMillis() < end) {
      try {
        Thread.sleep(10);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    assertNotNull(sentCommands);
    assertTrue(sentCommands.size() >= n, "commands sent: " + sentCommands);
  }
}
