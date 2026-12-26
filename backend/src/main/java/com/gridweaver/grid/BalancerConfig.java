package com.gridweaver.grid;

/**
 * @param targetLoadPct load an importing zone is brought down to
 * @param exporterMaxLoadPct an exporting zone never ends above this load after exporting
 * @param tieLineFraction max export as a fraction of the exporter's supply
 * @param minTransferKw ignore transfers smaller than this
 */
public record BalancerConfig(
    double targetLoadPct, double exporterMaxLoadPct, double tieLineFraction, double minTransferKw) {

  public static BalancerConfig defaults() {
    return new BalancerConfig(85, 70, 0.30, 5);
  }
}
