package com.gridweaver.api;

import com.gridweaver.config.GridProperties;
import com.gridweaver.ingestion.TcpIngestServer;
import com.gridweaver.sim.Simulator;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Optional in-process device fleet ({@code gridweaver.demo.nodes > 0}). Devices still connect over
 * real TCP sockets to the ingest port, so the demo exercises the full ingest path.
 */
@Component
@ConditionalOnExpression("${gridweaver.demo.nodes:0} > 0")
public class DemoService {

  private final GridProperties props;
  private final TcpIngestServer server;
  private Simulator sim;

  public DemoService(GridProperties props, TcpIngestServer server) {
    this.props = props;
    this.server = server;
  }

  @PostConstruct
  void start() {
    GridProperties.Demo d = props.demo();
    sim = new Simulator(new Simulator.Config(
        "127.0.0.1", server.localPort(), d.nodes(), d.intervalMs(), d.connectsPerSec(), 60));
    sim.start();
  }

  @PreDestroy
  void stop() {
    if (sim != null) {
      sim.close();
    }
  }

  public void storm(String zones, double severity) { sim.storm(zones, severity); }
  public void clear() { sim.clear(); }
  public int fault(int n) { return sim.faultBatteries(n); }

  public Map<String, Object> status() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("target", sim.target());
    m.put("connected", sim.connected());
    m.put("failed", sim.failed());
    m.put("sent", sim.sent());
    return m;
  }
}
