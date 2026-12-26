package com.gridweaver.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TelemetryCodec;
import com.gridweaver.ingestion.TelemetrySink;
import com.gridweaver.model.NodeType;
import com.gridweaver.model.Telemetry;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * WebSocket ingest for devices (/ws/ingest). Each connection is served by a Tomcat virtual thread
 * (spring.threads.virtual.enabled=true). Accepts, per text frame, either CSV lines
 * ({@code T,...}, newline separated) or a JSON object / array of objects:
 *
 * <pre>{"nodeId":"ZA-S-000001","type":"SOLAR","zone":"A","lat":12.97,"lon":77.59,
 *  "outputKw":3.1,"consumptionKw":0,"ratedKw":0,"soc":0,"fault":false,"ts":0}</pre>
 */
@Component
public class WsIngestHandler extends TextWebSocketHandler {

  private static final String ATTR_NODE = "gw.node";
  private static final String ATTR_CHANNEL = "gw.channel";

  private final TelemetrySink sink;
  private final IngestMetrics metrics;
  private final CommandRegistry commands;
  private final ObjectMapper mapper = new ObjectMapper();

  public WsIngestHandler(@Qualifier("ingestSink") TelemetrySink sink, IngestMetrics metrics,
      CommandRegistry commands) {
    this.sink = sink;
    this.metrics = metrics;
    this.commands = commands;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    metrics.connectionOpened();
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    String payload = message.getPayload().trim();
    if (payload.isEmpty()) {
      return;
    }
    try {
      if (payload.startsWith("T,")) {
        for (String line : payload.split("\n")) {
          if (!line.isBlank()) {
            deliver(session, TelemetryCodec.parse(line));
          }
        }
      } else if (payload.startsWith("[")) {
        for (JsonNode n : mapper.readTree(payload)) {
          deliver(session, fromJson(n));
        }
      } else if (payload.startsWith("{")) {
        deliver(session, fromJson(mapper.readTree(payload)));
      } else {
        metrics.parseError();
      }
    } catch (IOException | IllegalArgumentException e) {
      metrics.parseError();
    }
  }

  private void deliver(WebSocketSession session, Telemetry t) {
    if (session.getAttributes().get(ATTR_NODE) == null) {
      CommandRegistry.Channel ch = line -> {
        synchronized (session) {
          session.sendMessage(new TextMessage(line));
        }
      };
      session.getAttributes().put(ATTR_NODE, t.nodeId());
      session.getAttributes().put(ATTR_CHANNEL, ch);
      commands.register(t.nodeId(), ch);
    }
    metrics.message();
    try {
      sink.accept(t);
    } catch (RuntimeException e) {
      metrics.sinkError();
    }
  }

  static Telemetry fromJson(JsonNode n) {
    long ts = n.path("ts").asLong(0);
    return new Telemetry(
        n.path("nodeId").asText(null),
        NodeType.valueOf(n.path("type").asText("").toUpperCase()),
        n.path("zone").asText("A"),
        n.path("lat").asDouble(0),
        n.path("lon").asDouble(0),
        n.path("outputKw").asDouble(0),
        n.path("consumptionKw").asDouble(0),
        n.path("ratedKw").asDouble(0),
        n.path("soc").asDouble(0),
        n.path("fault").asBoolean(false),
        ts > 0 ? ts : System.currentTimeMillis());
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    Object id = session.getAttributes().get(ATTR_NODE);
    Object ch = session.getAttributes().get(ATTR_CHANNEL);
    if (id != null && ch instanceof CommandRegistry.Channel c) {
      commands.unregister((String) id, c);
    }
    metrics.connectionClosed();
  }
}
