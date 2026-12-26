import test from 'node:test';
import assert from 'node:assert/strict';
import { buildHeatGrid, heatCells, heatRgba, CELL_DEG } from '../heat.js';

const n = (type, lat, lon, value, state = '', offline = false) => ({ type, lat, lon, value, state, offline });

test('nodes in the same cell are summed, different cells are kept apart', () => {
  const grid = buildHeatGrid([
    n('S', 12.9701, 77.5901, 3), n('S', 12.9702, 77.5902, 2), n('C', 12.9703, 77.5903, 1.5),
    n('C', 13.2, 77.9, 4),
  ]);
  assert.equal(grid.size, 2);
  const cells = [...grid.values()];
  const near = cells.find((c) => c.gen > 0);
  assert.equal(near.gen, 5);
  assert.equal(near.cons, 1.5);
});

test('batteries count as generation only while discharging and as load while charging', () => {
  const grid = buildHeatGrid([
    n('B', 12.97, 77.59, 5, 'DISCHARGING'), n('B', 12.97, 77.59, 5, 'CHARGING'), n('B', 12.97, 77.59, 5, 'IDLE'), n('B', 12.97, 77.59, 5, 'FAULT'),
  ]);
  const c = [...grid.values()][0];
  assert.equal(c.gen, 5);
  assert.equal(c.cons, 5);
});

test('offline and unlocated nodes are ignored', () => {
  assert.equal(buildHeatGrid([n('S', 12.97, 77.59, 3, '', true), n('S', 0, 0, 3)]).size, 0);
});

test('cell centre lies inside its cell', () => {
  const [c] = buildHeatGrid([n('S', 12.97123, 77.59456, 1)]).values();
  assert.ok(Math.abs(c.lat - 12.97123) <= CELL_DEG / 2 + 1e-9);
  assert.ok(Math.abs(c.lon - 77.59456) <= CELL_DEG / 2 + 1e-9);
});

test('modes: gen, cons and signed net with max scale', () => {
  const grid = buildHeatGrid([n('S', 12.97, 77.59, 6), n('C', 12.97, 77.59, 2), n('C', 13.1, 77.7, 9)]);
  assert.equal(heatCells(grid, 'gen').max, 6);
  assert.equal(heatCells(grid, 'cons').max, 9);
  const net = heatCells(grid, 'net');
  assert.equal(net.max, 9);
  assert.deepEqual(net.cells.map((c) => c.v).sort((a, b) => a - b), [-9, 4]);
});

test('colours: net surplus is green, deficit red, alpha grows with intensity', () => {
  const [r1, g1] = heatRgba('net', 5, 10);
  assert.ok(g1 > r1);
  const [r2, g2] = heatRgba('net', -5, 10);
  assert.ok(r2 > g2);
  assert.ok(heatRgba('gen', 10, 10)[3] > heatRgba('gen', 1, 10)[3]);
  assert.equal(heatRgba('gen', 0, 0)[3], 0);
});
