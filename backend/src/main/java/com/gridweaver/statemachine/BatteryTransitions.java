package com.gridweaver.statemachine;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Single source of truth for the battery state graph. The Spring State Machine configuration is
 * generated from this table, and the plain-Java {@link TableTransitioner} reads the same table, so
 * tests that run without Spring still exercise the real transition rules.
 */
public final class BatteryTransitions {

  public record Row(BatteryState from, BatteryEvent event, BatteryState to) {}

  public static final List<Row> TABLE;

  static {
    List<Row> t = new ArrayList<>();
    t.add(new Row(BatteryState.IDLE, BatteryEvent.START_CHARGE, BatteryState.CHARGING));
    t.add(new Row(BatteryState.IDLE, BatteryEvent.START_DISCHARGE, BatteryState.DISCHARGING));
    t.add(new Row(BatteryState.CHARGING, BatteryEvent.GO_IDLE, BatteryState.IDLE));
    t.add(new Row(BatteryState.CHARGING, BatteryEvent.START_DISCHARGE, BatteryState.DISCHARGING));
    t.add(new Row(BatteryState.DISCHARGING, BatteryEvent.GO_IDLE, BatteryState.IDLE));
    t.add(new Row(BatteryState.DISCHARGING, BatteryEvent.START_CHARGE, BatteryState.CHARGING));
    for (BatteryState s : new BatteryState[] {
        BatteryState.IDLE, BatteryState.CHARGING, BatteryState.DISCHARGING}) {
      t.add(new Row(s, BatteryEvent.FAULT_DETECTED, BatteryState.FAULT));
    }
    t.add(new Row(BatteryState.FAULT, BatteryEvent.FAULT_CLEARED, BatteryState.IDLE));
    TABLE = List.copyOf(t);
  }

  private BatteryTransitions() {}

  public static Optional<BatteryState> next(BatteryState from, BatteryEvent event) {
    for (Row r : TABLE) {
      if (r.from() == from && r.event() == event) {
        return Optional.of(r.to());
      }
    }
    return Optional.empty();
  }
}
