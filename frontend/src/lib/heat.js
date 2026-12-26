/** Heatmap maths (no DOM): bin nodes into a fixed geographic grid and colour the cells. */

export const CELL_DEG = 0.004; // ~440 m

export const HEAT_MODES = {
  cons: 'Consumption',
  gen: 'Generation',
  net: 'Net balance',
};

/** Per-cell generation and consumption in kW. Offline nodes and nodes without a position are skipped. */
export function buildHeatGrid(nodes, cell = CELL_DEG) {
  const grid = new Map();
  for (const n of nodes) {
    if (n.offline || (n.lat === 0 && n.lon === 0)) continue;
    let gen = 0;
    let cons = 0;
    if (n.type === 'S') gen = n.value;
    else if (n.type === 'C') cons = n.value;
    else if (n.state === 'DISCHARGING') gen = n.value;
    else if (n.state === 'CHARGING') cons = n.value;
    else continue;
    const iy = Math.floor(n.lat / cell);
    const ix = Math.floor(n.lon / cell);
    const key = iy * 100000 + ix;
    let c = grid.get(key);
    if (!c) {
      c = { lat: (iy + 0.5) * cell, lon: (ix + 0.5) * cell, gen: 0, cons: 0 };
      grid.set(key, c);
    }
    c.gen += gen;
    c.cons += cons;
  }
  return grid;
}

/** Cells for a mode with a signed value v and the scale max (max |v|). */
export function heatCells(grid, mode) {
  const cells = [];
  let max = 0;
  for (const c of grid.values()) {
    const v = mode === 'gen' ? c.gen : mode === 'cons' ? c.cons : c.gen - c.cons;
    if (v === 0) continue;
    cells.push({ lat: c.lat, lon: c.lon, v });
    if (Math.abs(v) > max) max = Math.abs(v);
  }
  return { cells, max };
}

const lerp = (a, b, t) => Math.round(a + (b - a) * t);

/** [r,g,b,alpha] for a value; alpha rises with intensity so empty areas stay clear. */
export function heatRgba(mode, v, max) {
  if (!max) return [0, 0, 0, 0];
  const t = Math.min(1, Math.abs(v) / max);
  const alpha = 0.12 + 0.55 * t;
  if (mode === 'gen') return [lerp(250, 253, t), lerp(204, 224, t), lerp(21, 71, t), alpha];
  if (mode === 'cons') return [lerp(244, 239, t), lerp(114, 68, t), lerp(182, 68, t), alpha];
  return v >= 0 ? [34, 197, 94, alpha] : [239, 68, 68, alpha];
}
