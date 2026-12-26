package com.gridweaver.api;

import com.gridweaver.audit.AuditLog;
import com.gridweaver.grid.GridEngine;
import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.GridNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {

  private final GridEngine engine;
  private final AuditLog audit;
  private final DashboardHub hub;
  private final ObjectProvider<DemoService> demo;

  public ApiController(GridEngine engine, AuditLog audit, DashboardHub hub,
      ObjectProvider<DemoService> demo) {
    this.engine = engine;
    this.audit = audit;
    this.hub = hub;
    this.demo = demo;
  }

  @GetMapping("/metrics")
  public Map<String, Object> metrics() {
    return hub.metrics();
  }

  @GetMapping("/zones")
  public Map<String, Object> zones() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("zones", engine.zones());
    m.put("flows", engine.flows());
    return m;
  }

  @GetMapping("/nodes/{id}")
  public ResponseEntity<Map<String, Object>> node(@PathVariable String id) {
    GridNode n = engine.node(id);
    if (n == null) {
      return ResponseEntity.notFound().build();
    }
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", n.id());
    m.put("type", n.type());
    m.put("zone", n.zone());
    m.put("lat", n.lat());
    m.put("lon", n.lon());
    m.put("state", n.state());
    m.put("outputKw", n.outputKw());
    m.put("consumptionKw", n.consumptionKw());
    m.put("ratedKw", n.ratedKw());
    m.put("soc", n.soc());
    m.put("offline", n.offline());
    m.put("lastSeenMs", n.lastSeenMs());
    return ResponseEntity.ok(m);
  }

  /** Audit trail, newest first. Filter by kind (TRANSITION|BALANCE|SYSTEM) and/or node id. */
  @GetMapping("/audit")
  public List<AuditEvent> audit(
      @RequestParam(defaultValue = "200") int limit,
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String node) {
    return audit.recent(Math.min(Math.max(limit, 1), 5000), kind, node);
  }

  // ------------------------------------------------------------------ demo control

  @PostMapping("/demo/storm")
  public ResponseEntity<Map<String, Object>> storm(
      @RequestParam(defaultValue = "AB") String zones,
      @RequestParam(defaultValue = "0.9") double severity) {
    DemoService d = demo.getIfAvailable();
    if (d == null) {
      return noDemo();
    }
    d.storm(zones, severity);
    return ResponseEntity.ok(Map.of("storm", zones, "severity", severity));
  }

  @PostMapping("/demo/clear")
  public ResponseEntity<Map<String, Object>> clear() {
    DemoService d = demo.getIfAvailable();
    if (d == null) {
      return noDemo();
    }
    d.clear();
    return ResponseEntity.ok(Map.of("cleared", true));
  }

  @PostMapping("/demo/fault")
  public ResponseEntity<Map<String, Object>> fault(@RequestParam(defaultValue = "10") int count) {
    DemoService d = demo.getIfAvailable();
    if (d == null) {
      return noDemo();
    }
    return ResponseEntity.ok(Map.of("faulted", d.fault(count)));
  }

  @GetMapping("/demo/status")
  public ResponseEntity<Map<String, Object>> demoStatus() {
    DemoService d = demo.getIfAvailable();
    return d == null ? noDemo() : ResponseEntity.ok(d.status());
  }

  private static ResponseEntity<Map<String, Object>> noDemo() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(Map.of("error", "demo fleet disabled: set gridweaver.demo.nodes > 0"));
  }
}
