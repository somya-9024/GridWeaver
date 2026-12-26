import { CanvasLayer } from './CanvasLayer.js';
import { buildHeatGrid, heatCells, heatRgba, CELL_DEG } from './heat.js';

/** Heatmap overlay of consumption / generation / net balance, recomputed at most ~2x per second. */
export class HeatLayer extends CanvasLayer {
  constructor(store, mode = 'net') {
    super({ pane: 'overlayPane' });
    this.store = store;
    this.mode = mode;
    this._cells = { cells: [], max: 0 };
    this._computedAt = 0;
    this._dirty = true;
  }

  setMode(mode) {
    this.mode = mode;
    this._dirty = true;
    this.requestDraw();
  }

  onAdd(map) {
    super.onAdd(map);
    this._unsub = this.store.subscribe(() => {
      this._dirty = true;
      this.requestDraw();
    });
  }

  onRemove(map) {
    this._unsub?.();
    super.onRemove(map);
  }

  draw(ctx, map, size) {
    const now = performance.now();
    if (this._dirty && now - this._computedAt > 500) {
      this._cells = heatCells(buildHeatGrid(this.store.nodes.values()), this.mode);
      this._computedAt = now;
      this._dirty = false;
    } else if (this._dirty) {
      setTimeout(() => this.requestDraw(), 520 - (now - this._computedAt));
    }
    const { cells, max } = this._cells;
    if (!cells.length) return;

    const a = map.latLngToContainerPoint([12.97, 77.59]);
    const b = map.latLngToContainerPoint([12.97 + CELL_DEG, 77.59]);
    const radius = Math.max(16, Math.abs(a.y - b.y) * 2.2);
    for (const c of cells) {
      const p = map.latLngToContainerPoint([c.lat, c.lon]);
      if (p.x < -radius || p.y < -radius || p.x > size.x + radius || p.y > size.y + radius) continue;
      const [r, g, bl, al] = heatRgba(this.mode, c.v, max);
      const grad = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, radius);
      grad.addColorStop(0, `rgba(${r},${g},${bl},${al})`);
      grad.addColorStop(1, `rgba(${r},${g},${bl},0)`);
      ctx.fillStyle = grad;
      ctx.fillRect(p.x - radius, p.y - radius, radius * 2, radius * 2);
    }
  }
}
