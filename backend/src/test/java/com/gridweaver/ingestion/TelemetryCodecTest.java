package com.gridweaver.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.NodeType;
import com.gridweaver.model.Telemetry;
import org.junit.jupiter.api.Test;

class TelemetryCodecTest {

  @Test
  void roundTrip() {
    Telemetry t = new Telemetry("ZA-B-000042", NodeType.BATTERY, "a", 12.97161, 77.59461, 0, 0, 5, 63.5, true, 1700000000000L);
    Telemetry back = TelemetryCodec.parse(TelemetryCodec.encode(t));
    assertEquals("ZA-B-000042", back.nodeId());
    assertEquals(NodeType.BATTERY, back.type());
    assertEquals("A", back.zone());
    assertEquals(63.5, back.soc(), 1e-9);
    assertEquals(5.0, back.ratedKw(), 1e-9);
    assertTrue(back.fault());
    assertEquals(1700000000000L, back.ts());
  }

  @Test
  void rejectsMalformedLines() {
    assertThrows(IllegalArgumentException.class, () -> TelemetryCodec.parse("garbage"));
    assertThrows(IllegalArgumentException.class, () -> TelemetryCodec.parse("T,id,S,A"));
    assertThrows(IllegalArgumentException.class, () -> TelemetryCodec.parse("T,id,X,A,1,1,1,1,1,1,0,0"));
    assertThrows(IllegalArgumentException.class, () -> TelemetryCodec.parse("T,id,S,A,notnum,1,1,1,1,1,0,0"));
    assertThrows(IllegalArgumentException.class, () -> TelemetryCodec.parse(null));
  }

  @Test
  void telemetryClampsOutOfRangeValues() {
    Telemetry t = TelemetryCodec.parse("T,n1,B,A,1,1,-5,-1,5,250,0,0");
    assertEquals(0.0, t.outputKw(), 1e-9);
    assertEquals(100.0, t.soc(), 1e-9);
  }
}
