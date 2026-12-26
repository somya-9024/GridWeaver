package com.gridweaver.ingestion;

import com.gridweaver.model.Telemetry;

/** Where parsed telemetry goes: straight to the engine, or to Kafka first. */
@FunctionalInterface
public interface TelemetrySink {
  void accept(Telemetry t);
}
