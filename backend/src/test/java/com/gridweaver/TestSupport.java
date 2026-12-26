package com.gridweaver;

import com.gridweaver.model.NodeType;
import com.gridweaver.model.Telemetry;
import com.gridweaver.model.ZoneStats;

/** Small builders shared by the tests. */
public final class TestSupport {
  private TestSupport() {}

  public static Telemetry solar(String id, String zone, double kw) {
    return new Telemetry(id, NodeType.SOLAR, zone, 12.97, 77.59, kw, 0, 0, 0, false, 0);
  }

  public static Telemetry consumer(String id, String zone, double kw) {
    return new Telemetry(id, NodeType.CONSUMER, zone, 12.97, 77.59, 0, kw, 0, 0, false, 0);
  }

  public static Telemetry battery(String id, String zone, double soc, boolean fault) {
    return new Telemetry(id, NodeType.BATTERY, zone, 12.97, 77.59, 0, 0, 5.0, soc, fault, 0);
  }

  /** Zone with the given demand/supply (kW); load figures derived from them. */
  public static ZoneStats zone(String name, double demandKw, double supplyKw) {
    double load = supplyKw > 0 ? demandKw / supplyKw * 100.0 : 999.0;
    return new ZoneStats(name, 0, 0, 10, 0, demandKw, 0, 0, supplyKw, load, load, 0, 0, 0, 0, 0, 0,
        ZoneStats.statusFor(load));
  }
}
