package com.gridweaver.grid;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.Optional;

/** Decides which event (if any) a battery should receive given zone load and its own SoC. */
public final class BatteryPolicy {

  private BatteryPolicy() {}

  /**
   * @param loadPct baseline zone load: demand / (solar + feeder) * 100, batteries excluded so that
   *     reacting to load does not change the load being reacted to
   */
  public static Optional<BatteryEvent> decide(
      BatteryState state, double loadPct, double soc, PolicyConfig c) {
    boolean needsPower = loadPct > c.dischargeAbove() && soc > c.minSoc();
    return switch (state) {
      case FAULT -> Optional.empty();
      case IDLE -> {
        if (needsPower) {
          yield Optional.of(BatteryEvent.START_DISCHARGE);
        }
        if (loadPct < c.chargeBelow() && soc < c.maxSoc()) {
          yield Optional.of(BatteryEvent.START_CHARGE);
        }
        yield Optional.empty();
      }
      case CHARGING -> {
        if (needsPower) {
          yield Optional.of(BatteryEvent.START_DISCHARGE);
        }
        if (loadPct >= c.chargeStopAbove() || soc >= c.maxSoc()) {
          yield Optional.of(BatteryEvent.GO_IDLE);
        }
        yield Optional.empty();
      }
      case DISCHARGING -> {
        if (loadPct < c.dischargeStopBelow() || soc <= c.minSoc()) {
          yield Optional.of(BatteryEvent.GO_IDLE);
        }
        yield Optional.empty();
      }
    };
  }
}
