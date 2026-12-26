package com.gridweaver.bench;

import com.gridweaver.ingestion.CommandRegistry;
import com.gridweaver.ingestion.IngestMetrics;
import com.gridweaver.ingestion.TcpIngestServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Bare ingestion server (no Spring, no engine) for the concurrency audit. Runs the same
 * {@link TcpIngestServer} on either virtual or platform threads and prints its own resource usage
 * so the two models can be compared like for like.
 *
 * <pre>java -cp classes com.gridweaver.bench.StandaloneIngest --mode=virtual|platform --port=9200</pre>
 */
public final class StandaloneIngest {

  public static void main(String[] args) throws Exception {
    boolean virtual = true;
    int port = 9200;
    int reportSec = 5;
    for (String a : args) {
      String[] kv = a.replaceFirst("^--", "").split("=", 2);
      if (kv.length != 2) {
        continue;
      }
      switch (kv[0]) {
        case "mode" -> virtual = !kv[1].equals("platform");
        case "port" -> port = Integer.parseInt(kv[1]);
        case "report-sec" -> reportSec = Integer.parseInt(kv[1]);
        default -> { }
      }
    }
    IngestMetrics m = new IngestMetrics();
    CommandRegistry reg = new CommandRegistry();
    TcpIngestServer server = new TcpIngestServer(port, t -> { }, m, reg, virtual, 120_000, 8192);
    server.start();
    System.out.println("ingest mode=" + (virtual ? "virtual" : "platform") + " port=" + port
        + " pid=" + ProcessHandle.current().pid());

    long lastMsgs = 0;
    while (true) {
      Thread.sleep(reportSec * 1000L);
      long msgs = m.messages();
      Runtime rt = Runtime.getRuntime();
      System.out.printf("STAT mode=%s conns=%d peak=%d msgs=%d rate=%d/s rssMB=%d heapMB=%d jvmThreads=%d%n",
          virtual ? "virtual" : "platform", m.active(), m.peak(), msgs,
          (msgs - lastMsgs) / reportSec, rssMb(), (rt.totalMemory() - rt.freeMemory()) >> 20,
          java.lang.management.ManagementFactory.getThreadMXBean().getThreadCount());
      lastMsgs = msgs;
    }
  }

  static long rssMb() {
    try {
      List<String> lines = Files.readAllLines(Path.of("/proc/self/status"));
      for (String l : lines) {
        if (l.startsWith("VmRSS:")) {
          return Long.parseLong(l.replaceAll("[^0-9]", "")) / 1024;
        }
      }
    } catch (Exception ignored) {
      // non-Linux
    }
    return -1;
  }
}
