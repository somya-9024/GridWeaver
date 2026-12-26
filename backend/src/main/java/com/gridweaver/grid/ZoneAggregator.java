package com.gridweaver.grid;

import com.gridweaver.model.BatteryState;
import com.gridweaver.model.GridNode;
import com.gridweaver.model.ZoneStats;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Rolls node values up into per-zone statistics. */
public final class ZoneAggregator {

  private ZoneAggregator() {}

  private static final class Acc {
    int nodes;
    int consumers;
    double latSum;
    double lonSum;
    int located;
    double solar;
    double consumption;
    double discharge;
    double charge;
    int discharging;
    int charging;
    int idle;
    int fault;
  }

  /** Baseline load (batteries excluded) keyed by zone; used by the battery policy. */
  public static Map<String, Double> baselineLoad(
      Collection<GridNode> nodes, double feederKwPerConsumer) {
    Map<String, Acc> accs = accumulate(nodes);
    Map<String, Double> out = new TreeMap<>();
    accs.forEach((zone, a) -> out.put(zone, baseline(a, feederKwPerConsumer)));
    return out;
  }

  public static List<ZoneStats> compute(Collection<GridNode> nodes, double feederKwPerConsumer) {
    Map<String, Acc> accs = accumulate(nodes);
    List<ZoneStats> out = new ArrayList<>(accs.size());
    accs.forEach((zone, a) -> {
      double feeder = a.consumers * feederKwPerConsumer;
      double demand = a.consumption + a.charge;
      double supply = a.solar + feeder + a.discharge;
      double eff = supply > 0 ? demand / supply * 100.0 : (demand > 0 ? 999.0 : 0.0);
      out.add(new ZoneStats(
          zone,
          a.located > 0 ? a.latSum / a.located : 0,
          a.located > 0 ? a.lonSum / a.located : 0,
          a.nodes,
          r1(a.solar),
          r1(demand),
          r1(a.discharge),
          r1(feeder),
          r1(supply),
          r1(baseline(a, feederKwPerConsumer)),
          r1(eff),
          0,
          0,
          a.discharging,
          a.charging,
          a.idle,
          a.fault,
          ZoneStats.statusFor(eff)));
    });
    return out;
  }

  private static double baseline(Acc a, double feederKwPerConsumer) {
    double supply = a.solar + a.consumers * feederKwPerConsumer;
    return supply > 0 ? a.consumption / supply * 100.0 : (a.consumption > 0 ? 999.0 : 0.0);
  }

  private static Map<String, Acc> accumulate(Collection<GridNode> nodes) {
    Map<String, Acc> accs = new TreeMap<>();
    for (GridNode n : nodes) {
      Acc a = accs.computeIfAbsent(n.zone(), k -> new Acc());
      a.nodes++;
      if (n.lat() != 0 || n.lon() != 0) {
        a.latSum += n.lat();
        a.lonSum += n.lon();
        a.located++;
      }
      if (n.offline()) {
        continue;
      }
      switch (n.type()) {
        case SOLAR -> a.solar += n.outputKw();
        case CONSUMER -> {
          a.consumers++;
          a.consumption += n.consumptionKw();
        }
        case BATTERY -> {
          BatteryState s = n.state();
          switch (s) {
            case DISCHARGING -> {
              a.discharging++;
              a.discharge += n.ratedKw();
            }
            case CHARGING -> {
              a.charging++;
              a.charge += n.ratedKw();
            }
            case IDLE -> a.idle++;
            case FAULT -> a.fault++;
          }
        }
      }
    }
    return accs;
  }

  private static double r1(double v) {
    return Math.round(v * 10.0) / 10.0;
  }
}
