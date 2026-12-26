package com.gridweaver.audit;

import com.gridweaver.model.AuditEvent;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Bounded in-memory audit trail with an optional append-only JSON-lines file. Every battery
 * transition, regional transfer and system note passes through {@link #record}.
 */
public final class AuditLog implements AutoCloseable {

  private final int capacity;
  private final ConcurrentLinkedDeque<AuditEvent> events = new ConcurrentLinkedDeque<>();
  private final AtomicInteger size = new AtomicInteger();
  private final AtomicLong ids = new AtomicLong();
  private final List<Consumer<AuditEvent>> listeners = new CopyOnWriteArrayList<>();
  private final BufferedWriter file;

  public AuditLog(int capacity, Path filePath) {
    this.capacity = Math.max(10, capacity);
    BufferedWriter w = null;
    if (filePath != null) {
      try {
        if (filePath.getParent() != null) {
          Files.createDirectories(filePath.getParent());
        }
        w = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8,
            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (IOException e) {
        System.err.println("audit file disabled: " + e.getMessage());
      }
    }
    this.file = w;
  }

  public AuditLog(int capacity) {
    this(capacity, null);
  }

  public AuditEvent record(AuditEvent e) {
    AuditEvent stored = e.withId(ids.incrementAndGet());
    events.addLast(stored);
    if (size.incrementAndGet() > capacity) {
      if (events.pollFirst() != null) {
        size.decrementAndGet();
      }
    }
    writeToFile(stored);
    for (Consumer<AuditEvent> l : listeners) {
      try {
        l.accept(stored);
      } catch (RuntimeException ex) {
        // a broken listener must never break the audit trail
      }
    }
    return stored;
  }

  /** Newest first, optionally filtered by kind and/or node id (null = no filter). */
  public List<AuditEvent> recent(int limit, String kind, String nodeId) {
    List<AuditEvent> out = new ArrayList<>();
    Iterator<AuditEvent> it = events.descendingIterator();
    while (it.hasNext() && out.size() < limit) {
      AuditEvent e = it.next();
      if (kind != null && !kind.equalsIgnoreCase(e.kind())) {
        continue;
      }
      if (nodeId != null && !nodeId.equals(e.nodeId())) {
        continue;
      }
      out.add(e);
    }
    return out;
  }

  /** Events with id greater than afterId, oldest first. */
  public List<AuditEvent> since(long afterId, int limit) {
    List<AuditEvent> out = new ArrayList<>();
    for (AuditEvent e : events) {
      if (e.id() > afterId) {
        out.add(e);
        if (out.size() >= limit) {
          break;
        }
      }
    }
    return out;
  }

  public long totalRecorded() {
    return ids.get();
  }

  public void addListener(Consumer<AuditEvent> l) {
    listeners.add(l);
  }

  private synchronized void writeToFile(AuditEvent e) {
    if (file == null) {
      return;
    }
    try {
      file.write(toJson(e));
      file.newLine();
      file.flush();
    } catch (IOException ex) {
      // file sink is best-effort; in-memory trail remains authoritative
    }
  }

  static String toJson(AuditEvent e) {
    return "{\"id\":" + e.id()
        + ",\"ts\":" + e.ts()
        + ",\"kind\":" + q(e.kind())
        + ",\"nodeId\":" + q(e.nodeId())
        + ",\"zone\":" + q(e.zone())
        + ",\"from\":" + q(e.from())
        + ",\"to\":" + q(e.to())
        + ",\"event\":" + q(e.event())
        + ",\"loadPct\":" + e.loadPct()
        + ",\"soc\":" + e.soc()
        + ",\"message\":" + q(e.message()) + "}";
  }

  private static String q(String s) {
    if (s == null) {
      return "null";
    }
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  @Override
  public synchronized void close() {
    if (file != null) {
      try {
        file.close();
      } catch (IOException ignored) {
        // closing on shutdown
      }
    }
  }
}
