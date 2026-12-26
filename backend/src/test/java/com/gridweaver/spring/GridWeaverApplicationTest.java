package com.gridweaver.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.websocket.ContainerProvider;
import jakarta.websocket.WebSocketContainer;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Whole application with an in-process demo fleet (real TCP sockets), Kafka disabled: a dashboard
 * WebSocket must receive live data, a triggered storm must produce DISCHARGING transitions in the
 * audit trail, and the REST API must expose them.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "gridweaver.tcp-port=0",
        "gridweaver.tick-ms=100",
        "gridweaver.kafka.enabled=false",
        "gridweaver.demo.nodes=600",
        "gridweaver.demo.interval-ms=200",
        "gridweaver.demo.connects-per-sec=6000",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration"
    })
class GridWeaverApplicationTest {

  @LocalServerPort
  int port;

  @Autowired
  TestRestTemplate rest;

  private BlockingQueue<String> connectDashboard() throws Exception {
    WebSocketContainer container = ContainerProvider.getWebSocketContainer();
    container.setDefaultMaxTextMessageBufferSize(16 << 20);
    BlockingQueue<String> q = new LinkedBlockingQueue<>();
    new StandardWebSocketClient(container).execute(new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession s, TextMessage m) {
        q.add(m.getPayload());
      }
    }, "ws://localhost:" + port + "/ws/dashboard").get(10, TimeUnit.SECONDS);
    return q;
  }

  private static String waitFor(BlockingQueue<String> q, java.util.function.Predicate<String> p, int seconds)
      throws InterruptedException {
    long end = System.currentTimeMillis() + seconds * 1000L;
    while (System.currentTimeMillis() < end) {
      String m = q.poll(500, TimeUnit.MILLISECONDS);
      if (m != null && p.test(m)) {
        return m;
      }
    }
    return null;
  }

  @Test
  @SuppressWarnings("unchecked")
  void liveDashboardStormAndAuditTrail() throws Exception {
    BlockingQueue<String> ws = connectDashboard();

    String first = waitFor(ws, m -> m.startsWith("{\"type\":\"snapshot\""), 15);
    assertTrue(first != null, "dashboard receives a snapshot first");

    String populated = waitFor(ws, m -> m.contains("\"zones\":[{") && m.contains("\"nodes\":[["), 30);
    assertTrue(populated != null, "devices connect and telemetry reaches the dashboard");

    Map<String, Object> metrics = rest.getForObject("/api/metrics", Map.class);
    assertTrue(((Number) metrics.get("nodes")).intValue() > 100, "metrics: " + metrics);
    assertEquals(true, metrics.get("virtualThreads"));

    assertEquals(200, rest.postForEntity("/api/demo/storm?zones=AB&severity=0.9", null, Map.class)
        .getStatusCode().value());
    String discharge = waitFor(ws, m -> m.contains("\"to\":\"DISCHARGING\""), 10);
    assertTrue(discharge != null, "storm drives batteries to DISCHARGING within 10 s");

    var audit = rest.getForObject("/api/audit?kind=TRANSITION&limit=50", java.util.List.class);
    assertTrue(!audit.isEmpty(), "audit endpoint lists the transitions");

    assertEquals(200, rest.postForEntity("/api/demo/clear", null, Map.class).getStatusCode().value());
  }

  @Test
  void unknownNodeIs404() {
    assertEquals(404, rest.getForEntity("/api/nodes/nope", Map.class).getStatusCode().value());
  }

  @Test
  void webSocketIngestAcceptsJsonAndCsv() throws Exception {
    WebSocketContainer container = ContainerProvider.getWebSocketContainer();
    try (var client = new org.springframework.web.socket.client.standard.StandardWebSocketClient(container)
        .execute(new TextWebSocketHandler() { }, "ws://localhost:" + port + "/ws/ingest")
        .get(10, TimeUnit.SECONDS)) {
      client.sendMessage(new TextMessage("{\"nodeId\":\"ws-solar-1\",\"type\":\"SOLAR\",\"zone\":\"C\","
          + "\"lat\":12.95,\"lon\":77.58,\"outputKw\":3.2}"));
      client.sendMessage(new TextMessage("T,ws-cons-1,C,C,12.95,77.58,0,1.4,0,0,0,0"));
      long end = System.currentTimeMillis() + 10_000;
      int status = 404;
      while (status == 404 && System.currentTimeMillis() < end) {
        status = rest.getForEntity("/api/nodes/ws-solar-1", Map.class).getStatusCode().value();
        Thread.sleep(100);
      }
      assertEquals(200, status);
      assertEquals(200, rest.getForEntity("/api/nodes/ws-cons-1", Map.class).getStatusCode().value());
    }
  }
}
