package com.gridweaver.kafka;

import com.gridweaver.grid.GridEngine;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TelemetryCodec;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Consumer side: drains telemetry in batches into the state engine at its own pace. */
@Component
@ConditionalOnProperty(name = "gridweaver.kafka.enabled", havingValue = "true")
public class KafkaTelemetryConsumer {

  private final GridEngine engine;
  private final IngestMetrics metrics;

  public KafkaTelemetryConsumer(GridEngine engine, IngestMetrics metrics) {
    this.engine = engine;
    this.metrics = metrics;
  }

  @KafkaListener(
      topics = "${gridweaver.kafka.topic:gridweaver.telemetry}",
      groupId = "gridweaver-engine",
      concurrency = "${gridweaver.kafka.consumer-concurrency:4}")
  public void onBatch(List<String> lines) {
    for (String line : lines) {
      try {
        engine.accept(TelemetryCodec.parse(line));
      } catch (IllegalArgumentException e) {
        metrics.parseError();
      }
    }
  }
}
