import test from 'node:test';
import assert from 'node:assert/strict';
import { MockFeed, balance } from '../MockFeed.js';
import { GridStore } from '../GridStore.js';

function setup(nodes = 3000) {
  const store = new GridStore();
  const feed = new MockFeed((m) => store.applyMessage(m), { nodes, tickMs: 250 });
  feed.start();
  feed.stop(); // drive ticks by hand
  return { store, feed };
}

test('snapshot carries every node and six stable zones', () => {
  const { store } = setup();
  assert.equal(store.nodes.size, 3000);
  assert.equal(store.zones.length, 6);
  assert.ok(store.zones.every((z) => z.status === 'STABLE'), JSON.stringify(store.zones.map((z) => [z.zone, z.effectiveLoadPct])));
});

test('storm in A/B makes their batteries discharge, healthy zones stay idle', () => {
  const { store, feed } = setup();
  feed.tick();
  feed.storm('AB', 0.9);
  feed.tick();
  const inZone = (z, st) => [...store.nodes.values()].filter((n) => n.type === 'B' && z.includes(n.zone) && n.state === st).length;
  const all = [...store.nodes.values()].filter((n) => n.type === 'B' && 'AB'.includes(n.zone)).length;
  assert.ok(all > 0);
  assert.equal(inZone('AB', 'DISCHARGING'), all);
  assert.equal(inZone('CDEF', 'DISCHARGING'), 0);
  const audit = store.audit.filter((e) => e.kind === 'TRANSITION' && e.to === 'DISCHARGING');
  assert.equal(audit.length, all);
  assert.ok(audit.every((e) => e.loadPct > 80));
});

test('power is rerouted from healthy zones to the stormy ones and logged once', () => {
  const { store, feed } = setup();
  feed.storm('AB', 0.9);
  feed.tick();
  feed.tick();
  assert.ok(store.flows.length > 0);
  assert.ok(store.flows.every((f) => 'AB'.includes(f.to) && !'AB'.includes(f.from)));
  const before = store.audit.filter((e) => e.kind === 'BALANCE').length;
  feed.tick();
  assert.equal(store.audit.filter((e) => e.kind === 'BALANCE').length, before, 'steady flow must not spam the log');
});

test('clearing the storm releases the batteries', () => {
  const { store, feed } = setup();
  feed.storm('AB', 0.9);
  feed.tick();
  feed.clear();
  feed.tick();
  feed.tick();
  assert.equal([...store.nodes.values()].filter((n) => n.state === 'DISCHARGING').length, 0);
});

test('balance() matches the Java balancer on the unit-test example', () => {
  const z = (zone, demand, supply) => ({ zone, demandKw: demand, supplyKw: supply, effectiveLoadPct: (demand / supply) * 100 });
  const flows = balance([z('A', 100, 60), z('B', 40, 100)]);
  assert.equal(flows.length, 1);
  assert.equal(flows[0].from, 'B');
  assert.equal(flows[0].to, 'A');
  assert.ok(Math.abs(flows[0].kw - 30) < 0.11);
});
