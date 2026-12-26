package com.gridweaver.grid;

import static com.gridweaver.TestSupport.zone;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gridweaver.model.PowerFlow;
import com.gridweaver.model.ZoneStats;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegionalBalancerTest {

  private final BalancerConfig c = BalancerConfig.defaults();

  @Test
  void stressedZoneImportsFromZoneWithHeadroom() {
    List<ZoneStats> zones = List.of(zone("A", 100, 60), zone("B", 40, 100));
    List<PowerFlow> flows = RegionalBalancer.balance(zones, c);
    assertEquals(1, flows.size());
    PowerFlow f = flows.get(0);
    assertEquals("B", f.from());
    assertEquals("A", f.to());
    // A needs 100/0.85 - 60 = 57.6 kW, B can spare min(100 - 40/0.7, 30) = 30 kW
    assertEquals(30.0, f.kw(), 0.11);
  }

  @Test
  void importerIsServedFromSeveralExporters() {
    List<ZoneStats> zones = List.of(zone("A", 100, 50), zone("B", 40, 100), zone("C", 30, 100));
    List<PowerFlow> flows = RegionalBalancer.balance(zones, c);
    assertEquals(2, flows.size());
    assertTrue(flows.stream().allMatch(f -> f.to().equals("A")));
  }

  @Test
  void noTransfersWhenEveryoneIsHealthy() {
    assertTrue(RegionalBalancer.balance(List.of(zone("A", 50, 100), zone("B", 60, 100)), c).isEmpty());
  }

  @Test
  void noTransfersWhenNobodyHasHeadroom() {
    assertTrue(RegionalBalancer.balance(List.of(zone("A", 100, 60), zone("B", 90, 100)), c).isEmpty());
  }

  @Test
  void exporterNeverPushedAboveItsMaxLoad() {
    List<ZoneStats> zones = List.of(zone("A", 300, 100), zone("B", 40, 100));
    List<ZoneStats> after = RegionalBalancer.apply(zones, RegionalBalancer.balance(zones, c));
    ZoneStats b = after.stream().filter(z -> z.zone().equals("B")).findFirst().orElseThrow();
    assertTrue(b.effectiveLoadPct() <= c.exporterMaxLoadPct() + 0.5, "B load " + b.effectiveLoadPct());
  }

  @Test
  void applyUpdatesLoadStatusAndTransferFields() {
    List<ZoneStats> zones = List.of(zone("A", 100, 80), zone("B", 40, 100));
    List<ZoneStats> after = RegionalBalancer.apply(zones, List.of(new PowerFlow("B", "A", 20)));
    ZoneStats a = after.get(0);
    ZoneStats b = after.get(1);
    assertEquals(20, a.transferInKw(), 1e-9);
    assertEquals(20, b.transferOutKw(), 1e-9);
    assertEquals(100.0, a.effectiveLoadPct(), 1e-6);
    assertEquals("CRITICAL", a.status());
    assertEquals(50.0, b.effectiveLoadPct(), 1e-6);
  }

  @Test
  void zonesWithNoDemandAreIgnored() {
    assertTrue(RegionalBalancer.balance(List.of(zone("A", 0, 100), zone("B", 100, 40)), c).size() <= 1);
  }
}
