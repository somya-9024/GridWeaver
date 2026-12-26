package com.gridweaver.grid;

/**
 * @param staleMs a node silent for longer than this is marked offline
 * @param feederKwPerConsumer grid import capacity per consumer; baseline supply = solar + feeder
 * @param maxDeltaNodes cap on node updates drained per tick (smooths 50k-node bursts)
 */
public record EngineConfig(
    long staleMs,
    double feederKwPerConsumer,
    int maxDeltaNodes,
    PolicyConfig policy,
    BalancerConfig balancer) {

  public static EngineConfig defaults() {
    return new EngineConfig(15_000, 0.6, 20_000, PolicyConfig.defaults(), BalancerConfig.defaults());
  }
}
