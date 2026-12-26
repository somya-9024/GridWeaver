package com.gridweaver.ingestion;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Downlink path: remembers how to reach each connected device so the engine can push commands such
 * as DISCHARGE back down the same connection. Writes happen on their own virtual threads so a slow
 * device can never stall the engine tick.
 */
public final class CommandRegistry implements AutoCloseable {

  /** A way to write one line to a device. */
  @FunctionalInterface
  public interface Channel {
    void write(String line) throws IOException;
  }

  private final ConcurrentHashMap<String, Channel> channels = new ConcurrentHashMap<>();
  private final ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();

  public void register(String nodeId, Channel ch) {
    channels.put(nodeId, ch);
  }

  public void unregister(String nodeId, Channel ch) {
    channels.remove(nodeId, ch);
  }

  public int size() {
    return channels.size();
  }

  /** Fire-and-forget; returns false when the node has no live connection. */
  public boolean send(String nodeId, String command) {
    Channel ch = channels.get(nodeId);
    if (ch == null) {
      return false;
    }
    writers.execute(() -> {
      try {
        ch.write("CMD," + command);
      } catch (IOException e) {
        channels.remove(nodeId, ch);
      }
    });
    return true;
  }

  @Override
  public void close() {
    writers.shutdown();
  }
}
