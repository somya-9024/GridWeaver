package com.gridweaver.model;

/**
 * One IoT ping. Solar nodes fill outputKw, consumers fill consumptionKw, batteries fill soc/ratedKw.
 */
public record Telemetry(
    String nodeId,
    NodeType type,
    String zone,
    double lat,
    double lon,
    double outputKw,
    double consumptionKw,
    double ratedKw,
    double soc,
    boolean fault,
    long ts) {

  public Telemetry {
    if (nodeId == null || nodeId.isBlank()) {
      throw new IllegalArgumentException("nodeId required");
    }
    if (type == null) {
      throw new IllegalArgumentException("type required");
    }
    zone = (zone == null || zone.isBlank()) ? "A" : zone.trim().toUpperCase();
    outputKw = Math.max(0, outputKw);
    consumptionKw = Math.max(0, consumptionKw);
    ratedKw = Math.max(0, ratedKw);
    soc = Math.min(100, Math.max(0, soc));
  }
}
