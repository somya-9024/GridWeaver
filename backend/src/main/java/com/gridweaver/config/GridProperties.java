package com.gridweaver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "gridweaver")
public record GridProperties(
    @DefaultValue("9100") int tcpPort,
    @DefaultValue("true") boolean virtualThreads,
    @DefaultValue("120000") int idleTimeoutMs,
    @DefaultValue("250") long tickMs,
    @DefaultValue("15000") long staleMs,
    @DefaultValue("0.6") double feederKwPerConsumer,
    @DefaultValue("20000") int maxDeltaNodes,
    @DefaultValue("20000") int auditCapacity,
    @DefaultValue("") String auditFile,
    @DefaultValue Kafka kafka,
    @DefaultValue Policy policy,
    @DefaultValue Balancer balancer,
    @DefaultValue Demo demo) {

  public record Kafka(
      @DefaultValue("false") boolean enabled,
      @DefaultValue("gridweaver.telemetry") String topic,
      @DefaultValue("12") int partitions,
      @DefaultValue("4") int consumerConcurrency) {}

  public record Policy(
      @DefaultValue("80") double dischargeAbove,
      @DefaultValue("65") double dischargeStopBelow,
      @DefaultValue("50") double chargeBelow,
      @DefaultValue("60") double chargeStopAbove,
      @DefaultValue("10") double minSoc,
      @DefaultValue("98") double maxSoc) {}

  public record Balancer(
      @DefaultValue("85") double targetLoadPct,
      @DefaultValue("70") double exporterMaxLoadPct,
      @DefaultValue("0.30") double tieLineFraction,
      @DefaultValue("5") double minTransferKw) {}

  public record Demo(
      @DefaultValue("0") int nodes,
      @DefaultValue("2000") long intervalMs,
      @DefaultValue("2500") int connectsPerSec) {}
}
