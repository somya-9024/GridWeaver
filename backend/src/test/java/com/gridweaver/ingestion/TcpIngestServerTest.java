package com.gridweaver.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.Telemetry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TcpIngestServerTest {

  private static void await(java.util.function.BooleanSupplier cond, long ms) throws InterruptedException {
    long end = System.currentTimeMillis() + ms;
    while (!cond.getAsBoolean() && System.currentTimeMillis() < end) {
      Thread.sleep(20);
    }
  }

  @Test
  void thousandsOfConcurrentConnectionsAreServed() throws Exception {
    int conns = 2000;
    int perConn = 3;
    IngestMetrics m = new IngestMetrics();
    Set<String> seen = ConcurrentHashMap.newKeySet();
    try (CommandRegistry reg = new CommandRegistry();
        TcpIngestServer server = new TcpIngestServer(0, t -> seen.add(t.nodeId()), m, reg, true, 30_000, 4096)) {
      server.start();
      CountDownLatch allConnected = new CountDownLatch(conns);
      CountDownLatch release = new CountDownLatch(1);
      List<Thread> clients = new ArrayList<>();
      for (int i = 0; i < conns; i++) {
        final int id = i;
        clients.add(Thread.ofVirtual().start(() -> {
          try (Socket s = new Socket("127.0.0.1", server.localPort())) {
            allConnected.countDown();
            release.await(); // hold every connection open at the same time
            OutputStream out = s.getOutputStream();
            for (int k = 0; k < perConn; k++) {
              out.write(("T,dev" + id + ",S,A,12.9,77.5,3.0,0,0,0,0," + k + "\n").getBytes(StandardCharsets.UTF_8));
            }
            out.write("this is not telemetry\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            Thread.sleep(300);
          } catch (IOException | InterruptedException e) {
            // surfaces as missing messages below
          }
        }));
      }
      assertTrue(allConnected.await(30, TimeUnit.SECONDS), "clients connected");
      await(() -> m.active() >= conns, 15_000);
      assertEquals(conns, m.active(), "all connections concurrently open");
      release.countDown();
      for (Thread t : clients) {
        t.join();
      }
      await(() -> m.messages() >= (long) conns * perConn, 15_000);
      assertEquals((long) conns * perConn, m.messages());
      assertEquals(conns, m.parseErrors());
      assertEquals(conns, seen.size());
      await(() -> m.active() == 0, 15_000);
      assertEquals(0, m.active());
      assertEquals(conns, m.peak());
    }
  }

  @Test
  void commandsFlowBackDownTheSameConnection() throws Exception {
    IngestMetrics m = new IngestMetrics();
    try (CommandRegistry reg = new CommandRegistry();
        TcpIngestServer server = new TcpIngestServer(0, t -> { }, m, reg, true, 30_000, 128)) {
      server.start();
      try (Socket s = new Socket("127.0.0.1", server.localPort())) {
        s.setSoTimeout(5000);
        s.getOutputStream().write("HELLO,bat-1\n".getBytes(StandardCharsets.UTF_8));
        s.getOutputStream().flush();
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        assertEquals("OK", in.readLine());
        assertTrue(reg.send("bat-1", "DISCHARGE"));
        assertEquals("CMD,DISCHARGE", in.readLine());
        assertTrue(!reg.send("unknown", "IDLE"));
      }
      await(() -> reg.size() == 0, 5000);
      assertEquals(0, reg.size(), "channel unregistered after disconnect");
    }
  }

  @Test
  void sinkFailureIsCountedAndConnectionSurvives() throws Exception {
    IngestMetrics m = new IngestMetrics();
    int[] calls = {0};
    TelemetrySink flaky = (Telemetry t) -> {
      if (calls[0]++ == 0) {
        throw new IllegalStateException("kafka down");
      }
    };
    try (CommandRegistry reg = new CommandRegistry();
        TcpIngestServer server = new TcpIngestServer(0, flaky, m, reg, true, 30_000, 128)) {
      server.start();
      try (Socket s = new Socket("127.0.0.1", server.localPort())) {
        OutputStream out = s.getOutputStream();
        out.write("T,n,S,A,1,1,1,0,0,0,0,0\nT,n,S,A,1,1,2,0,0,0,0,0\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
        await(() -> m.messages() >= 2, 5000);
      }
      assertEquals(2, m.messages());
      assertEquals(1, m.sinkErrors());
    }
  }

  @Test
  void idleConnectionsAreReaped() throws Exception {
    IngestMetrics m = new IngestMetrics();
    try (CommandRegistry reg = new CommandRegistry();
        TcpIngestServer server = new TcpIngestServer(0, t -> { }, m, reg, true, 300, 128)) {
      server.start();
      try (Socket s = new Socket("127.0.0.1", server.localPort())) {
        await(() -> m.active() == 1, 3000);
        assertEquals(1, m.active());
        await(() -> m.active() == 0, 3000);
        assertEquals(0, m.active());
      }
    }
  }
}
