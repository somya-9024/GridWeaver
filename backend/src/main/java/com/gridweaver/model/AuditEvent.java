package com.gridweaver.model;

/** One row of the audit trail: a battery transition, a regional transfer or a system note. */
public record AuditEvent(
    long id,
    long ts,
    String kind,
    String nodeId,
    String zone,
    String from,
    String to,
    String event,
    double loadPct,
    double soc,
    String message) {

  public static final String TRANSITION = "TRANSITION";
  public static final String BALANCE = "BALANCE";
  public static final String SYSTEM = "SYSTEM";

  public static AuditEvent transition(String nodeId, String zone, BatteryState from, BatteryState to,
      BatteryEvent event, double loadPct, double soc, String reason) {
    return new AuditEvent(0, System.currentTimeMillis(), TRANSITION, nodeId, zone, from.name(),
        to.name(), event.name(), loadPct, soc, reason);
  }

  public static AuditEvent balance(String fromZone, String toZone, double kw, String message) {
    return new AuditEvent(0, System.currentTimeMillis(), BALANCE, null, fromZone + ">" + toZone,
        fromZone, toZone, "TRANSFER", 0, kw, message);
  }

  public static AuditEvent system(String message) {
    return new AuditEvent(0, System.currentTimeMillis(), SYSTEM, null, null, null, null, null, 0, 0,
        message);
  }

  public AuditEvent withId(long newId) {
    return new AuditEvent(newId, ts, kind, nodeId, zone, from, to, event, loadPct, soc, message);
  }
}
