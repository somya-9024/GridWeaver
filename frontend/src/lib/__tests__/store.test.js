import test from 'node:test';
import assert from 'node:assert/strict';
import { GridStore } from '../GridStore.js';
import { auditToCsv } from '../format.js';

const node = (id, type, zone, state = '', value = 1, soc = 50, off = 0) => [id, type, zone, 12.97, 77.59, state, value, soc, off];

test('snapshot then delta updates nodes in place', () => {
  const s = new GridStore();
  s.applyMessage({ type: 'snapshot', ts: 1000, nodes: [node('a', 'S', 'A', '', 3), node('b', 'B', 'A', 'IDLE', 5)], zones: [], flows: [], audit: [], metrics: {} }, 1100);
  assert.equal(s.nodes.size, 2);
  assert.equal(s.latencyMs, 100);
  s.applyMessage({ type: 'delta', ts: 2000, nodes: [node('a', 'S', 'A', '', 0.3), node('b', 'B', 'A', 'DISCHARGING', 5)] }, 2050);
  assert.equal(s.nodes.size, 2);
  assert.equal(s.nodes.get('a').value, 0.3);
  assert.equal(s.nodes.get('b').state, 'DISCHARGING');
  assert.equal(s.summary().DISCHARGING, 1);
  assert.equal(s.summary().solarLow, 1);
});

test('a new snapshot replaces everything (reconnect / backend restart)', () => {
  const s = new GridStore();
  s.applyMessage({ type: 'snapshot', ts: 1, nodes: [node('a', 'S', 'A')], audit: [{ id: 5, ts: 1, kind: 'SYSTEM' }] });
  s.applyMessage({ type: 'snapshot', ts: 2, nodes: [node('z', 'C', 'B')], audit: [{ id: 1, ts: 2, kind: 'SYSTEM' }] });
  assert.deepEqual([...s.nodes.keys()], ['z']);
  assert.equal(s.audit.length, 1);
  assert.equal(s.lastAuditId, 1);
});

test('audit events are de-duplicated by id and capped', () => {
  const s = new GridStore({ auditMax: 5 });
  s.applyMessage({ type: 'snapshot', ts: 1, nodes: [], audit: [{ id: 1 }, { id: 2 }] });
  s.applyMessage({ type: 'delta', ts: 2, audit: [{ id: 2 }, { id: 3 }] });
  assert.deepEqual(s.audit.map((e) => e.id), [1, 2, 3]);
  s.applyMessage({ type: 'delta', ts: 3, audit: [4, 5, 6, 7, 8].map((id) => ({ id })) });
  assert.deepEqual(s.audit.map((e) => e.id), [4, 5, 6, 7, 8]);
});

test('mergeHistory adds only unseen events, sorted by id', () => {
  const s = new GridStore();
  s.applyMessage({ type: 'snapshot', ts: 1, nodes: [], audit: [{ id: 10 }, { id: 11 }] });
  assert.equal(s.mergeHistory([{ id: 11 }, { id: 9 }, { id: 8 }]), 2);
  assert.deepEqual(s.audit.map((e) => e.id), [8, 9, 10, 11]);
  assert.equal(s.mergeHistory([{ id: 8 }]), 0);
});

test('subscribers are notified once per message and can unsubscribe', () => {
  const s = new GridStore();
  let calls = 0;
  const off = s.subscribe(() => calls++);
  s.applyMessage({ type: 'delta', ts: 1, nodes: [] });
  s.applyMessage({ type: 'delta', ts: 2, nodes: [] });
  off();
  s.applyMessage({ type: 'delta', ts: 3, nodes: [] });
  assert.equal(calls, 2);
});

test('unknown / empty messages are ignored', () => {
  const s = new GridStore();
  s.applyMessage(null);
  s.applyMessage({ type: 'hello' });
  assert.equal(s.version, 0);
});

test('offline flag and totals', () => {
  const s = new GridStore();
  s.applyMessage({
    type: 'snapshot', ts: 1, nodes: [node('a', 'S', 'A', '', 3, 0, 1)],
    zones: [{ zone: 'A', solarKw: 10, demandKw: 20, supplyKw: 25, batteryDischargeKw: 5 }, { zone: 'B', solarKw: 1, demandKw: 2, supplyKw: 3, batteryDischargeKw: 0 }],
  });
  assert.equal(s.summary().offline, 1);
  assert.deepEqual(s.totals(), { solar: 11, demand: 22, supply: 28, discharge: 5 });
});

test('csv export escapes quotes', () => {
  const csv = auditToCsv([{ id: 1, ts: 0, kind: 'SYSTEM', message: 'say "hi", ok' }]);
  assert.match(csv, /"say ""hi"", ok"/);
  assert.equal(csv.split('\n').length, 2);
});

test('applying a 50k-node snapshot and a 20k-node delta is fast enough for 4 Hz updates', () => {
  const nodes = Array.from({ length: 50000 }, (_, i) => node(`n${i}`, 'S', 'A', '', 3));
  const s = new GridStore();
  let t0 = performance.now();
  s.applyMessage({ type: 'snapshot', ts: 1, nodes });
  const snapMs = performance.now() - t0;
  const delta = Array.from({ length: 20000 }, (_, i) => node(`n${i}`, 'S', 'A', '', 0.3));
  t0 = performance.now();
  s.applyMessage({ type: 'delta', ts: 2, nodes: delta });
  const deltaMs = performance.now() - t0;
  t0 = performance.now();
  s.summary();
  const sumMs = performance.now() - t0;
  console.log(`  50k snapshot ${snapMs.toFixed(1)} ms, 20k delta ${deltaMs.toFixed(1)} ms, summary ${sumMs.toFixed(1)} ms`);
  assert.ok(snapMs < 500 && deltaMs < 250 && sumMs < 100);
});
