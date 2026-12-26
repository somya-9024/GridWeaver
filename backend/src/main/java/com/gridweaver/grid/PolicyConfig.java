package com.gridweaver.grid;

/**
 * Thresholds for the battery policy, in percent of zone load / battery SoC. The gap between start
 * and stop thresholds is the hysteresis that prevents batteries flapping on noisy telemetry.
 */
public record PolicyConfig(
    double dischargeAbove,
    double dischargeStopBelow,
    double chargeBelow,
    double chargeStopAbove,
    double minSoc,
    double maxSoc) {

  public static PolicyConfig defaults() {
    return new PolicyConfig(80, 65, 50, 60, 10, 98);
  }
}
