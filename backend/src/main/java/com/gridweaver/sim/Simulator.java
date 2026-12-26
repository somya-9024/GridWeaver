package com.gridweaver.sim;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mock IoT fleet: one virtual thread (plus one reader thread) per device, each holding a real TCP
 * connection to the ingest port. Used standalone ({@link #main}), from the backend demo service and
 * from the concurrency audit.
 *
 * <p>Fleet mix: 30% solar, 10% battery, 60% consumers, spread over zones A-F laid out around a
 * city centre. Devices obey downlink {@code CMD,DISCHARGE|CHARGE|IDLE|FAULT} commands, so SoC
 * really moves when the engine fires state-machine events.
 */
public final class Simulator implements AutoCloseable {

  public static final double CENTER_LAT = 12.9716;
  public static final double CENTER_LON = 77.5946;
  public static final String ZONES = "ABCDEF";

  public record Config(
      String host, int port, int nodes, long intervalMs, int connectsPerSec, double accel) {
    public static Config of(String host, int port, int nodes) {
      return new Config(host, port, nodes, 2000, 2500, 60);
    }
  }

  private final Config cfg;
  private final double[] clearSky = new double[ZONES.length()];
  private final double[] demandBoost = new double[ZONES.length()];
  private final AtomicInteger connected = new AtomicInteger();
  private final AtomicInteger failed = new AtomicInteger();
  private final AtomicLong sent = new AtomicLong();
  private final List<Device> batteries = new ArrayList<>();
  private volatile boolean running = true;
  private Thread launcher;

  public Simulator(Config cfg) {
    this.cfg = cfg;
    Arrays.fill(clearSky, 1.0);
    Arrays.fill(demandBoost, 1.0);
  }

  // ------------------------------------------------------------------ control

  public void start() {
    launcher = Thread.ofPlatform().name("sim-launcher").daemon(true).start(this::launchAll);
  }

  /** Sudden storm: solar output in the given zones drops to (1 - severity) of clear sky. */
  public void storm(String zones, double severity) {
    double sev = Math.min(1.0, Math.max(0.0, severity));
    for (char z : zones.toUpperCase().toCharArray()) {
      int i = ZONES.indexOf(z);
      if (i >= 0) {
        clearSky[i] = 1.0 - sev;
        demandBoost[i] = 1.0 + 0.15 * sev;
      }
    }
  }

  public void clear() {
    Arrays.fill(clearSky, 1.0);
    Arrays.fill(demandBoost, 1.0);
  }

  /** Makes up to n batteries report a fault for the next 20 s. */
  public int faultBatteries(int n) {
    int hit = 0;
    synchronized (batteries) {
      for (Device d : batteries) {
        if (hit >= n) {
          break;
        }
        d.faultUntil = System.currentTimeMillis() + 20_000;
        hit++;
      }
    }
    return hit;
  }

  public int connected() { return connected.get(); }
  public int failed() { return failed.get(); }
  public long sent() { return sent.get(); }
  public int target() { return cfg.nodes(); }

  @Override
  public void close() {
    running = false;
  }

  // ------------------------------------------------------------------ fleet

  private void launchAll() {
    int batch = Math.max(1, cfg.connectsPerSec() / 20);
    for (int i = 0; i < cfg.nodes() && running; i++) {
      Device d = new Device(i);
      if (d.type == 'B') {
        synchronized (batteries) {
          batteries.add(d);
        }
      }
      Thread.ofVirtual().name("sim-" + i).start(d);
      if (i % batch == batch - 1) {
        try {
          Thread.sleep(50);
        } catch (InterruptedException e) {
          return;
        }
      }
    }
  }

  private final class Device implements Runnable {
    final int index;
    final String id;
    final int zoneIdx;
    final char type;
    final double lat;
    final double lon;
    final double peakKw;
    final double baseKw;
    final double ratedKw = 5.0;
    final double capacityKwh = 13.5;
    volatile String mode = "IDLE";
    volatile long faultUntil;
    double soc;

    Device(int index) {
      this.index = index;
      Random r = new Random(index * 7919L + 13);
      this.zoneIdx = index % ZONES.length();
      int roll = (index / ZONES.length()) % 10;
      this.type = roll < 3 ? 'S' : (roll == 3 ? 'B' : 'C');
      this.id = "Z" + ZONES.charAt(zoneIdx) + "-" + type + "-" + String.format("%06d", index);
      int row = zoneIdx / 3;
      int col = zoneIdx % 3;
      double zoneLat = CENTER_LAT + 0.045 - row * 0.09;
      double zoneLon = CENTER_LON - 0.075 + col * 0.075;
      this.lat = zoneLat + r.nextGaussian() * 0.016;
      this.lon = zoneLon + r.nextGaussian() * 0.020;
      this.peakKw = 2.5 + r.nextDouble() * 3.0;
      this.baseKw = 0.8 + r.nextDouble() * 1.4;
      this.soc = 40 + r.nextDouble() * 55;
    }

    @Override
    public void run() {
      Random rnd = ThreadLocalRandom.current();
      try (Socket s = new Socket(cfg.host(), cfg.port())) {
        s.setTcpNoDelay(true);
        connected.incrementAndGet();
        OutputStream out = s.getOutputStream();
        Thread.ofVirtual().name("sim-rd-" + index).start(() -> readCommands(s));
        write(out, "HELLO," + id);
        Thread.sleep((long) (rnd.nextDouble() * cfg.intervalMs()));
        long last = System.currentTimeMillis();
        while (running && !s.isClosed()) {
          long now = System.currentTimeMillis();
          double dtHours = (now - last) / 3_600_000.0 * cfg.accel();
          last = now;
          write(out, line(now, dtHours, rnd));
          sent.incrementAndGet();
          Thread.sleep(cfg.intervalMs() + (long) (rnd.nextGaussian() * cfg.intervalMs() * 0.05));
        }
      } catch (IOException e) {
        failed.incrementAndGet();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        connected.updateAndGet(c -> Math.max(0, c - 1));
      }
    }

    private String line(long now, double dtHours, Random rnd) {
      double out = 0;
      double cons = 0;
      boolean fault = false;
      switch (type) {
        case 'S' -> out = peakKw * clearSky[zoneIdx] * (0.9 + 0.2 * rnd.nextDouble());
        case 'C' -> cons = baseKw * demandBoost[zoneIdx] * (0.85 + 0.3 * rnd.nextDouble());
        default -> {
          switch (mode) {
            case "DISCHARGE" -> soc -= ratedKw * dtHours / capacityKwh * 100.0;
            case "CHARGE" -> soc += ratedKw * dtHours / capacityKwh * 100.0;
            default -> { }
          }
          soc = Math.min(100, Math.max(0, soc));
          fault = now < faultUntil;
        }
      }
      return String.format(Locale.ROOT, "T,%s,%c,%c,%.5f,%.5f,%.2f,%.2f,%.2f,%.2f,%d,%d",
          id, type, ZONES.charAt(zoneIdx), lat, lon, out, cons,
          type == 'B' ? ratedKw : 0.0, soc, fault ? 1 : 0, now);
    }

    private void readCommands(Socket s) {
      try (BufferedReader in = new BufferedReader(
          new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8), 256)) {
        String l;
        while ((l = in.readLine()) != null) {
          if (l.startsWith("CMD,")) {
            mode = l.substring(4).trim();
          }
        }
      } catch (IOException ignored) {
        // connection closed
      }
    }

    private void write(OutputStream out, String l) throws IOException {
      out.write((l + "\n").getBytes(StandardCharsets.UTF_8));
      out.flush();
    }
  }

  // ------------------------------------------------------------------ CLI

  public static void main(String[] args) throws Exception {
    String host = "127.0.0.1";
    int port = 9100;
    int nodes = 10_000;
    long interval = 2000;
    int rate = 2500;
    int stormAt = -1;
    String stormZones = "AB";
    double severity = 0.9;
    int duration = 0;
    for (String a : args) {
      String[] kv = a.replaceFirst("^--", "").split("=", 2);
      if (kv.length != 2) {
        continue;
      }
      switch (kv[0]) {
        case "host" -> host = kv[1];
        case "port" -> port = Integer.parseInt(kv[1]);
        case "nodes" -> nodes = Integer.parseInt(kv[1]);
        case "interval-ms" -> interval = Long.parseLong(kv[1]);
        case "rate" -> rate = Integer.parseInt(kv[1]);
        case "storm-at" -> stormAt = Integer.parseInt(kv[1]);
        case "storm-zones" -> stormZones = kv[1];
        case "severity" -> severity = Double.parseDouble(kv[1]);
        case "duration" -> duration = Integer.parseInt(kv[1]);
        default -> System.err.println("unknown option " + a);
      }
    }
    Simulator sim = new Simulator(new Config(host, port, nodes, interval, rate, 60));
    sim.start();
    System.out.printf("simulator: %d devices -> %s:%d (stdin: storm [zones] [severity] | clear | fault N | quit)%n",
        nodes, host, port);

    Thread.ofVirtual().start(() -> {
      try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in))) {
        String l;
        while ((l = in.readLine()) != null) {
          String[] p = l.trim().split("\\s+");
          switch (p[0]) {
            case "storm" -> sim.storm(p.length > 1 ? p[1] : "AB", p.length > 2 ? Double.parseDouble(p[2]) : 0.9);
            case "clear" -> sim.clear();
            case "fault" -> System.out.println("faulted " + sim.faultBatteries(p.length > 1 ? Integer.parseInt(p[1]) : 10));
            case "quit" -> System.exit(0);
            default -> { }
          }
        }
      } catch (IOException ignored) {
        // stdin closed
      }
    });

    long startedAt = System.currentTimeMillis();
    long lastSent = 0;
    boolean stormFired = false;
    while (true) {
      Thread.sleep(5000);
      long s = sim.sent();
      long upSec = (System.currentTimeMillis() - startedAt) / 1000;
      System.out.printf("t=%ds connected=%d/%d failed=%d sent=%d (%d msg/s)%n",
          upSec, sim.connected(), nodes, sim.failed(), s, (s - lastSent) / 5);
      lastSent = s;
      if (stormAt >= 0 && !stormFired && upSec >= stormAt) {
        sim.storm(stormZones, severity);
        stormFired = true;
        System.out.println("STORM in zones " + stormZones + " severity " + severity);
      }
      if (duration > 0 && upSec >= duration) {
        System.exit(0);
      }
    }
  }
}
