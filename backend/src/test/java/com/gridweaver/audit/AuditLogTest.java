package com.gridweaver.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AuditLogTest {

  private static AuditEvent tr(String node) {
    return AuditEvent.transition(node, "A", BatteryState.IDLE, BatteryState.DISCHARGING,
        BatteryEvent.START_DISCHARGE, 90, 50, "test");
  }

  @Test
  void assignsIncreasingIdsAndReturnsNewestFirst() {
    AuditLog log = new AuditLog(100);
    log.record(tr("n1"));
    log.record(tr("n2"));
    List<AuditEvent> recent = log.recent(10, null, null);
    assertEquals(2, recent.size());
    assertEquals("n2", recent.get(0).nodeId());
    assertTrue(recent.get(0).id() > recent.get(1).id());
  }

  @Test
  void ringBufferDropsOldestBeyondCapacity() {
    AuditLog log = new AuditLog(10);
    for (int i = 0; i < 25; i++) {
      log.record(tr("n" + i));
    }
    assertEquals(10, log.recent(100, null, null).size());
    assertEquals(25, log.totalRecorded());
    assertEquals("n24", log.recent(1, null, null).get(0).nodeId());
  }

  @Test
  void filtersByKindAndNode() {
    AuditLog log = new AuditLog(100);
    log.record(tr("n1"));
    log.record(AuditEvent.balance("A", "B", 12, "x"));
    log.record(AuditEvent.system("boot"));
    assertEquals(1, log.recent(10, "BALANCE", null).size());
    assertEquals(1, log.recent(10, "transition", "n1").size());
    assertEquals(0, log.recent(10, "TRANSITION", "nope").size());
  }

  @Test
  void sinceReturnsOnlyNewerEventsOldestFirst() {
    AuditLog log = new AuditLog(100);
    for (int i = 0; i < 5; i++) {
      log.record(tr("n" + i));
    }
    List<AuditEvent> s = log.since(3, 10);
    assertEquals(2, s.size());
    assertEquals(4, s.get(0).id());
  }

  @Test
  void brokenListenerDoesNotLoseEvents() {
    AuditLog log = new AuditLog(100);
    AtomicInteger seen = new AtomicInteger();
    log.addListener(e -> { throw new IllegalStateException("boom"); });
    log.addListener(e -> seen.incrementAndGet());
    log.record(tr("n1"));
    assertEquals(1, log.recent(10, null, null).size());
    assertEquals(1, seen.get());
  }

  @Test
  void concurrentWritersKeepEveryId() throws Exception {
    AuditLog log = new AuditLog(100_000);
    Thread[] ts = new Thread[8];
    for (int i = 0; i < ts.length; i++) {
      ts[i] = Thread.ofVirtual().start(() -> {
        for (int j = 0; j < 1000; j++) {
          log.record(tr("n"));
        }
      });
    }
    for (Thread t : ts) {
      t.join();
    }
    assertEquals(8000, log.totalRecorded());
    assertEquals(8000, log.recent(100_000, null, null).size());
  }
}
