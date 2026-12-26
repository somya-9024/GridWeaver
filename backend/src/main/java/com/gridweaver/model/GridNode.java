package com.gridweaver.model;

import java.util.function.LongSupplier;

/**
 * Live in-memory view of one device. Fields are volatile because telemetry threads (virtual or Kafka
 * workers), the engine tick and the dashboard broadcaster all touch the same node.
 */
public final class GridNode {

  private final String id;
  private final NodeType type;

  private volatile String zone = "A";
  private volatile double lat;
  private volatile double lon;
  private volatile double outputKw;
  private volatile double consumptionKw;
  private volatile double ratedKw;
  private volatile double soc;
  private volatile BatteryState state = BatteryState.IDLE;
  private volatile long lastSeenMs;
  private volatile boolean offline;
  private volatile long version;

  // last values pushed to dashboards, used to suppress noise-level changes
  private volatile double pubOutput = -1;
  private volatile double pubConsumption = -1;
  private volatile double pubSoc = -1;

  public GridNode(String id, NodeType type) {
    this.id = id;
    this.type = type;
  }

  /** Applies a ping. Returns true when something a dashboard would show has changed. */
  public boolean update(Telemetry t, long nowMs, LongSupplier versions) {
    boolean changed = offline;
    if (!t.zone().equals(zone)) {
      zone = t.zone();
      changed = true;
    }
    if ((t.lat() != 0 || t.lon() != 0) && (t.lat() != lat || t.lon() != lon)) {
      lat = t.lat();
      lon = t.lon();
      changed = true;
    }
    if (Math.abs(t.outputKw() - pubOutput) >= 0.1) {
      pubOutput = t.outputKw();
      changed = true;
    }
    if (Math.abs(t.consumptionKw() - pubConsumption) >= 0.1) {
      pubConsumption = t.consumptionKw();
      changed = true;
    }
    if (Math.abs(t.soc() - pubSoc) >= 1.0) {
      pubSoc = t.soc();
      changed = true;
    }
    outputKw = t.outputKw();
    consumptionKw = t.consumptionKw();
    ratedKw = t.ratedKw();
    soc = t.soc();
    lastSeenMs = nowMs;
    offline = false;
    if (changed) {
      version = versions.getAsLong();
    }
    return changed;
  }

  /** Power this node injects (+) or draws (-) from its zone, in kW. */
  public double netKw() {
    if (offline) {
      return 0;
    }
    return switch (type) {
      case SOLAR -> outputKw;
      case CONSUMER -> -consumptionKw;
      case BATTERY -> switch (state) {
        case DISCHARGING -> ratedKw;
        case CHARGING -> -ratedKw;
        default -> 0;
      };
    };
  }

  public boolean isStale(long nowMs, long staleMs) {
    return lastSeenMs > 0 && nowMs - lastSeenMs > staleMs;
  }

  public void markOffline(long newVersion) {
    if (!offline) {
      offline = true;
      version = newVersion;
    }
  }

  public void setState(BatteryState s, long newVersion) {
    this.state = s;
    this.version = newVersion;
  }

  public String id() { return id; }
  public NodeType type() { return type; }
  public String zone() { return zone; }
  public double lat() { return lat; }
  public double lon() { return lon; }
  public double outputKw() { return outputKw; }
  public double consumptionKw() { return consumptionKw; }
  public double ratedKw() { return ratedKw; }
  public double soc() { return soc; }
  public BatteryState state() { return state; }
  public boolean offline() { return offline; }
  public long version() { return version; }
  public long lastSeenMs() { return lastSeenMs; }
}
