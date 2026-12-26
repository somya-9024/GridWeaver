package com.gridweaver.config;

import com.gridweaver.audit.AuditLog;
import com.gridweaver.grid.BalancerConfig;
import com.gridweaver.grid.EngineConfig;
import com.gridweaver.grid.GridEngine;
import com.gridweaver.grid.PolicyConfig;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TcpIngestServer;
import com.gridweaver.ingestion.TelemetrySink;
import com.gridweaver.kafka.KafkaTelemetryPublisher;
import com.gridweaver.model.AuditEvent;
import com.gridweaver.statemachine.BatteryTransitioner;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Wires the plain-Java core (engine, ingest, audit) into the Spring context. */
@Configuration
public class GridConfig {

  @Bean
  EngineConfig engineConfig(GridProperties p) {
    GridProperties.Policy pol = p.policy();
    GridProperties.Balancer bal = p.balancer();
    return new EngineConfig(
        p.staleMs(),
        p.feederKwPerConsumer(),
        p.maxDeltaNodes(),
        new PolicyConfig(pol.dischargeAbove(), pol.dischargeStopBelow(), pol.chargeBelow(),
            pol.chargeStopAbove(), pol.minSoc(), pol.maxSoc()),
        new BalancerConfig(bal.targetLoadPct(), bal.exporterMaxLoadPct(), bal.tieLineFraction(),
            bal.minTransferKw()));
  }

  @Bean
  AuditLog auditLog(GridProperties p) {
    AuditLog log = new AuditLog(p.auditCapacity(),
        p.auditFile().isBlank() ? null : Path.of(p.auditFile()));
    log.record(AuditEvent.system("GridWeaver started (virtualThreads=" + p.virtualThreads()
        + ", kafka=" + p.kafka().enabled() + ")"));
    return log;
  }

  @Bean
  CommandRegistry commandRegistry() {
    return new CommandRegistry();
  }

  @Bean
  IngestMetrics ingestMetrics() {
    return new IngestMetrics();
  }

  @Bean
  GridEngine gridEngine(EngineConfig cfg, BatteryTransitioner transitioner, AuditLog audit,
      CommandRegistry commands) {
    return new GridEngine(cfg, transitioner, audit, commands);
  }

  /**
   * Where ingest threads hand telemetry: Kafka when enabled (decoupling ingestion from the state
   * machine), otherwise straight into the engine.
   */
  @Bean("ingestSink")
  @Primary
  TelemetrySink ingestSink(GridEngine engine, ObjectProvider<KafkaTelemetryPublisher> kafka) {
    KafkaTelemetryPublisher publisher = kafka.getIfAvailable();
    if (publisher != null) {
      return publisher::publish;
    }
    return engine::accept;
  }

  @Bean(initMethod = "start")
  TcpIngestServer tcpIngestServer(GridProperties p, TelemetrySink ingestSink, IngestMetrics metrics,
      CommandRegistry commands) {
    return new TcpIngestServer(p.tcpPort(), ingestSink, metrics, commands, p.virtualThreads(),
        p.idleTimeoutMs(), 8192);
  }
}
