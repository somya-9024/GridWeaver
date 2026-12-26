package com.gridweaver.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import com.gridweaver.statemachine.BatteryStateMachineConfig;
import com.gridweaver.statemachine.BatteryTransitioner;
import com.gridweaver.statemachine.SpringBatteryTransitioner;
import com.gridweaver.statemachine.TableTransitioner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Proves the real Spring State Machine accepts exactly the transitions of the shared table: every
 * (state, event) pair must give the same answer as the plain-Java {@link TableTransitioner}.
 */
@SpringBootTest(classes = {BatteryStateMachineConfig.class, SpringBatteryTransitioner.class})
class BatteryStateMachineSpringTest {

  @Autowired
  private SpringBatteryTransitioner springMachine;

  private final BatteryTransitioner table = new TableTransitioner();

  @Test
  void everyStateEventPairMatchesTheTransitionTable() {
    for (BatteryState s : BatteryState.values()) {
      for (BatteryEvent e : BatteryEvent.values()) {
        assertEquals(table.fire(s, e), springMachine.fire(s, e), s + " + " + e);
      }
    }
  }

  @Test
  void idleBatteryDischargesOnEvent() {
    assertEquals(BatteryState.DISCHARGING,
        springMachine.fire(BatteryState.IDLE, BatteryEvent.START_DISCHARGE).orElseThrow());
  }

  @Test
  void pooledMachinesAreSafeUnderConcurrentUse() throws Exception {
    try (var exec = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
      for (int i = 0; i < 5000; i++) {
        final boolean discharge = i % 2 == 0;
        futures.add(exec.submit(() -> {
          var r = discharge
              ? springMachine.fire(BatteryState.IDLE, BatteryEvent.START_DISCHARGE)
              : springMachine.fire(BatteryState.FAULT, BatteryEvent.START_DISCHARGE);
          return discharge ? r.orElseThrow() == BatteryState.DISCHARGING : r.isEmpty();
        }));
      }
      for (var f : futures) {
        assertEquals(true, f.get());
      }
    }
  }
}
