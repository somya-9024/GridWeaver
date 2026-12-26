package com.gridweaver.statemachine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import org.junit.jupiter.api.Test;

class BatteryTransitionsTest {

  private final BatteryTransitioner t = new TableTransitioner();

  @Test
  void legalTransitions() {
    assertEquals(BatteryState.DISCHARGING, t.fire(BatteryState.IDLE, BatteryEvent.START_DISCHARGE).orElseThrow());
    assertEquals(BatteryState.CHARGING, t.fire(BatteryState.IDLE, BatteryEvent.START_CHARGE).orElseThrow());
    assertEquals(BatteryState.IDLE, t.fire(BatteryState.DISCHARGING, BatteryEvent.GO_IDLE).orElseThrow());
    assertEquals(BatteryState.IDLE, t.fire(BatteryState.CHARGING, BatteryEvent.GO_IDLE).orElseThrow());
    assertEquals(BatteryState.DISCHARGING, t.fire(BatteryState.CHARGING, BatteryEvent.START_DISCHARGE).orElseThrow());
    assertEquals(BatteryState.IDLE, t.fire(BatteryState.FAULT, BatteryEvent.FAULT_CLEARED).orElseThrow());
  }

  @Test
  void faultReachableFromEveryWorkingState() {
    for (BatteryState s : new BatteryState[] {BatteryState.IDLE, BatteryState.CHARGING, BatteryState.DISCHARGING}) {
      assertEquals(BatteryState.FAULT, t.fire(s, BatteryEvent.FAULT_DETECTED).orElseThrow());
    }
  }

  @Test
  void faultedBatteryRejectsEverythingExceptClear() {
    for (BatteryEvent e : BatteryEvent.values()) {
      boolean accepted = t.fire(BatteryState.FAULT, e).isPresent();
      assertEquals(e == BatteryEvent.FAULT_CLEARED, accepted, "FAULT + " + e);
    }
  }

  @Test
  void nonsenseEventsAreRejected() {
    assertTrue(t.fire(BatteryState.IDLE, BatteryEvent.GO_IDLE).isEmpty());
    assertTrue(t.fire(BatteryState.IDLE, BatteryEvent.FAULT_CLEARED).isEmpty());
    assertTrue(t.fire(BatteryState.DISCHARGING, BatteryEvent.START_DISCHARGE).isEmpty());
  }
}
