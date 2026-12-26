package com.gridweaver.ingestion;

import com.gridweaver.model.NodeType;
import com.gridweaver.model.Telemetry;
import java.util.Locale;

/**
 * Compact line protocol shared by the TCP ingest, the simulator and the Kafka topic:
 *
 * <pre>T,nodeId,type(S|B|C),zone,lat,lon,outputKw,consumptionKw,ratedKw,soc,fault(0|1),ts</pre>
 *
 * Downlink commands to devices look like {@code CMD,DISCHARGE}.
 */
public final class TelemetryCodec {

  private TelemetryCodec() {}

  public static Telemetry parse(String line) {
    if (line == null) {
      throw new IllegalArgumentException("null line");
    }
    String[] p = line.trim().split(",", -1);
    if (p.length < 12 || !p[0].equals("T")) {
      throw new IllegalArgumentException("bad telemetry line: " + abbreviate(line));
    }
    try {
      return new Telemetry(
          p[1],
          typeOf(p[2]),
          p[3],
          Double.parseDouble(p[4]),
          Double.parseDouble(p[5]),
          Double.parseDouble(p[6]),
          Double.parseDouble(p[7]),
          Double.parseDouble(p[8]),
          Double.parseDouble(p[9]),
          p[10].equals("1"),
          Long.parseLong(p[11]));
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("bad number in: " + abbreviate(line), e);
    }
  }

  public static String encode(Telemetry t) {
    return String.format(Locale.ROOT, "T,%s,%s,%s,%.5f,%.5f,%.2f,%.2f,%.2f,%.2f,%d,%d",
        t.nodeId(), t.type().code(), t.zone(), t.lat(), t.lon(), t.outputKw(), t.consumptionKw(),
        t.ratedKw(), t.soc(), t.fault() ? 1 : 0, t.ts());
  }

  public static NodeType typeOf(String code) {
    return switch (code) {
      case "S" -> NodeType.SOLAR;
      case "B" -> NodeType.BATTERY;
      case "C" -> NodeType.CONSUMER;
      default -> throw new IllegalArgumentException("unknown node type: " + code);
    };
  }

  private static String abbreviate(String s) {
    return s.length() > 80 ? s.substring(0, 80) + "..." : s;
  }
}
