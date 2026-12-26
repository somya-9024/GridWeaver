package com.gridweaver.grid;

import com.gridweaver.model.PowerFlow;
import com.gridweaver.model.ZoneStats;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Greedy inter-zone balancing: zones above the target load import from zones with headroom. Pure
 * function of the zone stats, so it is deterministic and unit-testable.
 */
public final class RegionalBalancer {

  private RegionalBalancer() {}

  private static final class Side {
    final ZoneStats z;
    double remaining;

    Side(ZoneStats z, double remaining) {
      this.z = z;
      this.remaining = remaining;
    }
  }

  public static List<PowerFlow> balance(List<ZoneStats> zones, BalancerConfig c) {
    List<Side> importers = new ArrayList<>();
    List<Side> exporters = new ArrayList<>();

    for (ZoneStats z : zones) {
      if (z.demandKw() <= 0) {
        continue;
      }
      double needed = z.demandKw() / (c.targetLoadPct() / 100.0) - z.supplyKw();
      if (z.effectiveLoadPct() > c.targetLoadPct() && needed >= c.minTransferKw()) {
        importers.add(new Side(z, needed));
        continue;
      }
      double keepSupply = z.demandKw() / (c.exporterMaxLoadPct() / 100.0);
      double spare = Math.min(z.supplyKw() - keepSupply, z.supplyKw() * c.tieLineFraction());
      if (spare >= c.minTransferKw()) {
        exporters.add(new Side(z, spare));
      }
    }

    importers.sort(Comparator.comparingDouble((Side s) -> s.remaining).reversed());
    exporters.sort(Comparator.comparingDouble((Side s) -> s.remaining).reversed());

    List<PowerFlow> flows = new ArrayList<>();
    for (Side imp : importers) {
      for (Side exp : exporters) {
        if (imp.remaining < c.minTransferKw()) {
          break;
        }
        if (exp.remaining < c.minTransferKw()) {
          continue;
        }
        double kw = Math.min(imp.remaining, exp.remaining);
        flows.add(new PowerFlow(exp.z.zone(), imp.z.zone(), round1(kw)));
        imp.remaining -= kw;
        exp.remaining -= kw;
      }
    }
    return flows;
  }

  /** Applies flows to zone stats, returning updated stats in the same order. */
  public static List<ZoneStats> apply(List<ZoneStats> zones, List<PowerFlow> flows) {
    List<ZoneStats> out = new ArrayList<>(zones.size());
    for (ZoneStats z : zones) {
      double in = 0;
      double outKw = 0;
      for (PowerFlow f : flows) {
        if (f.to().equals(z.zone())) {
          in += f.kw();
        }
        if (f.from().equals(z.zone())) {
          outKw += f.kw();
        }
      }
      out.add(in == 0 && outKw == 0 ? z : z.withTransfers(in, outKw));
    }
    return out;
  }

  private static double round1(double v) {
    return Math.round(v * 10.0) / 10.0;
  }
}
