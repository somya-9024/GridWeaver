package com.gridweaver.model;

/**
 * Aggregated view of one grid zone.
 *
 * <p>loadPct is the "grid_load" the battery policy reacts to: consumption divided by what the zone
 * can supply without storage (solar + feeder). effectiveLoadPct includes storage and inter-zone
 * transfers and is what the operator uses to judge stability.
 */
public record ZoneStats(
    String zone,
    double lat,
    double lon,
    int nodes,
    double solarKw,
    double demandKw,
    double batteryDischargeKw,
    double feederKw,
    double supplyKw,
    double loadPct,
    double effectiveLoadPct,
    double transferInKw,
    double transferOutKw,
    int discharging,
    int charging,
    int idle,
    int fault,
    String status) {

  public static String statusFor(double effectiveLoadPct) {
    if (effectiveLoadPct >= 100) {
      return "CRITICAL";
    }
    if (effectiveLoadPct >= 85) {
      return "STRESSED";
    }
    return "STABLE";
  }

  /** Same zone after applying inter-zone power transfers. */
  public ZoneStats withTransfers(double in, double out) {
    double newSupply = supplyKw + in - out;
    double eff = newSupply > 0 ? demandKw / newSupply * 100.0 : 999.0;
    return new ZoneStats(zone, lat, lon, nodes, solarKw, demandKw, batteryDischargeKw, feederKw,
        newSupply, loadPct, eff, in, out, discharging, charging, idle, fault, statusFor(eff));
  }
}
