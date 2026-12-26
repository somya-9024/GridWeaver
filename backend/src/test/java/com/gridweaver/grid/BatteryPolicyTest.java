package com.gridweaver.grid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BatteryPolicyTest {

  private final PolicyConfig c = PolicyConfig.defaults();

  private Optional<BatteryEvent> decide(BatteryState s, double load, double soc) {
    return BatteryPolicy.decide(s, load, soc, c);
  }

  @Test
  void dischargesWhenLoadAbove80() {
    assertEquals(BatteryEvent.START_DISCHARGE, decide(BatteryState.IDLE, 80.1, 60).orElseThrow());
    assertEquals(BatteryEvent.START_DISCHARGE, decide(BatteryState.CHARGING, 120, 60).orElseThrow());
  }

  @Test
  void exactly80DoesNotTrigger() {
    assertTrue(decide(BatteryState.IDLE, 80.0, 60).isEmpty());
  }

  @Test
  void emptyBatteryNeverDischarges() {
    assertTrue(decide(BatteryState.IDLE, 150, 10).isEmpty());
    assertEquals(BatteryEvent.GO_IDLE, decide(BatteryState.DISCHARGING, 150, 10).orElseThrow());
  }

  @Test
  void hysteresisKeepsDischargingBetween65And80() {
    for (double load = 65; load <= 80; load += 3) {
      assertTrue(decide(BatteryState.DISCHARGING, load, 50).isEmpty(), "load " + load);
    }
    assertEquals(BatteryEvent.GO_IDLE, decide(BatteryState.DISCHARGING, 64.9, 50).orElseThrow());
  }

  @Test
  void chargesOnlyWhenLoadLowAndNotFull() {
    assertEquals(BatteryEvent.START_CHARGE, decide(BatteryState.IDLE, 40, 50).orElseThrow());
    assertTrue(decide(BatteryState.IDLE, 40, 98).isEmpty());
    assertTrue(decide(BatteryState.IDLE, 55, 50).isEmpty());
  }

  @Test
  void chargingStopsWhenLoadRisesOrBatteryFull() {
    assertTrue(decide(BatteryState.CHARGING, 55, 50).isEmpty());
    assertEquals(BatteryEvent.GO_IDLE, decide(BatteryState.CHARGING, 60, 50).orElseThrow());
    assertEquals(BatteryEvent.GO_IDLE, decide(BatteryState.CHARGING, 30, 98).orElseThrow());
  }

  @Test
  void faultedBatteryIsLeftAlone() {
    assertTrue(decide(BatteryState.FAULT, 200, 90).isEmpty());
    assertTrue(decide(BatteryState.FAULT, 10, 10).isEmpty());
  }
}
