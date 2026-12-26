package com.gridweaver.ingestion;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/** Cheap lock-free counters for the ingestion layer. */
public final class IngestMetrics {

  private final AtomicInteger activeConnections = new AtomicInteger();
  private final AtomicInteger peakConnections = new AtomicInteger();
  private final LongAdder totalConnections = new LongAdder();
  private final LongAdder messages = new LongAdder();
  private final LongAdder parseErrors = new LongAdder();
  private final LongAdder sinkErrors = new LongAdder();

  public void connectionOpened() {
    totalConnections.increment();
    int now = activeConnections.incrementAndGet();
    peakConnections.accumulateAndGet(now, Math::max);
  }

  public void connectionClosed() {
    activeConnections.decrementAndGet();
  }

  public void message() { messages.increment(); }
  public void parseError() { parseErrors.increment(); }
  public void sinkError() { sinkErrors.increment(); }

  public int active() { return activeConnections.get(); }
  public int peak() { return peakConnections.get(); }
  public long messages() { return messages.sum(); }
  public long parseErrors() { return parseErrors.sum(); }
  public long sinkErrors() { return sinkErrors.sum(); }
  public long totalConnections() { return totalConnections.sum(); }

  public Map<String, Object> snapshot() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("activeConnections", active());
    m.put("peakConnections", peak());
    m.put("totalConnections", totalConnections());
    m.put("messages", messages());
    m.put("parseErrors", parseErrors());
    m.put("sinkErrors", sinkErrors());
    return m;
  }
}
