package com.gridweaver.kafka;

import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TelemetryCodec;
import com.gridweaver.model.Telemetry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Producer side of the decoupling: ingest threads only serialise and enqueue, so a slow state
 * machine can never back up into socket handling. Messages are keyed by node id, which keeps every
 * device's pings ordered within its partition.
 *
 * <p>If the producer buffer fills, {@code send} blocks (bounded by max.block.ms). On a virtual
 * thread that costs almost nothing and doubles as back-pressure on the device connection.
 */
@Component
@ConditionalOnProperty(name = "gridweaver.kafka.enabled", havingValue = "true")
public class KafkaTelemetryPublisher {

  private final KafkaTemplate<String, String> template;
  private final String topic;
  private final IngestMetrics metrics;

  public KafkaTelemetryPublisher(KafkaTemplate<String, String> template,
      com.gridweaver.config.GridProperties props, IngestMetrics metrics) {
    this.template = template;
    this.topic = props.kafka().topic();
    this.metrics = metrics;
  }

  public void publish(Telemetry t) {
    template.send(topic, t.nodeId(), TelemetryCodec.encode(t)).whenComplete((r, ex) -> {
      if (ex != null) {
        metrics.sinkError();
      }
    });
  }
}
