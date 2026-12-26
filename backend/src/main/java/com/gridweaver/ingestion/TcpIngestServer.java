package com.gridweaver.ingestion;

import com.gridweaver.model.Telemetry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;

/**
 * Thread-per-connection TCP ingest. With {@code virtualThreads=true} every device connection runs
 * on its own virtual thread, so 50k+ idle-most-of-the-time sockets cost kilobytes each instead of a
 * megabyte-reserved OS thread. {@code false} runs the identical code on platform threads, which is
 * what the concurrency audit compares against.
 */
public final class TcpIngestServer implements AutoCloseable {

  private final int port;
  private final TelemetrySink sink;
  private final IngestMetrics metrics;
  private final CommandRegistry commands;
  private final boolean virtualThreads;
  private final int idleTimeoutMs;
  private final int backlog;

  private volatile ServerSocket serverSocket;
  private volatile boolean closed;
  private Thread acceptThread;

  public TcpIngestServer(int port, TelemetrySink sink, IngestMetrics metrics,
      CommandRegistry commands, boolean virtualThreads, int idleTimeoutMs, int backlog) {
    this.port = port;
    this.sink = sink;
    this.metrics = metrics;
    this.commands = commands;
    this.virtualThreads = virtualThreads;
    this.idleTimeoutMs = idleTimeoutMs;
    this.backlog = backlog;
  }

  public void start() throws IOException {
    serverSocket = new ServerSocket(port, backlog);
    acceptThread = Thread.ofPlatform().name("tcp-accept").daemon(true).start(this::acceptLoop);
  }

  public int localPort() {
    return serverSocket.getLocalPort();
  }

  private void acceptLoop() {
    while (!closed) {
      try {
        Socket s = serverSocket.accept();
        Runnable task = () -> handle(s);
        if (virtualThreads) {
          Thread.ofVirtual().name("iot-conn").start(task);
        } else {
          Thread.ofPlatform().name("iot-conn").daemon(true).start(task);
        }
      } catch (SocketException e) {
        if (closed) {
          return;
        }
      } catch (IOException | OutOfMemoryError e) {
        // fd exhaustion or "unable to create native thread": keep accepting, count it
        metrics.sinkError();
        try {
          Thread.sleep(20);
        } catch (InterruptedException ie) {
          return;
        }
      }
    }
  }

  private void handle(Socket socket) {
    metrics.connectionOpened();
    String registeredId = null;
    CommandRegistry.Channel channel = null;
    try (socket) {
      socket.setTcpNoDelay(true);
      socket.setSoTimeout(idleTimeoutMs);
      OutputStream out = socket.getOutputStream();
      Object writeLock = new Object();
      CommandRegistry.Channel ch = line -> {
        synchronized (writeLock) {
          out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
          out.flush();
        }
      };
      BufferedReader in = new BufferedReader(
          new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8), 1024);
      String line;
      while ((line = in.readLine()) != null) {
        if (line.isEmpty()) {
          continue;
        }
        if (line.startsWith("HELLO,")) {
          String id = line.substring(6).trim();
          if (!id.isEmpty()) {
            registeredId = id;
            channel = ch;
            commands.register(id, ch);
            ch.write("OK");
          }
          continue;
        }
        Telemetry t;
        try {
          t = TelemetryCodec.parse(line);
        } catch (IllegalArgumentException e) {
          metrics.parseError();
          continue;
        }
        if (registeredId == null) {
          registeredId = t.nodeId();
          channel = ch;
          commands.register(registeredId, ch);
        }
        metrics.message();
        try {
          sink.accept(t);
        } catch (RuntimeException e) {
          metrics.sinkError();
        }
      }
    } catch (IOException e) {
      // timeout, reset or remote close: the device is gone
    } finally {
      if (registeredId != null && channel != null) {
        commands.unregister(registeredId, channel);
      }
      metrics.connectionClosed();
    }
  }

  @Override
  public void close() {
    closed = true;
    try {
      if (serverSocket != null) {
        serverSocket.close();
      }
    } catch (IOException ignored) {
      // shutting down
    }
  }
}
