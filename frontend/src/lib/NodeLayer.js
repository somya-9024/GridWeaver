import { CanvasLayer } from './CanvasLayer.js';
import { nodeColor, BATTERY_COLOR } from './constants.js';

const FLASH_MS = 700;

/**
 * Draws every node of the store on ONE canvas (50k+ markers). Per-frame work:
 *  1. project lat/lon -> absolute pixel once per zoom level (cached on the node),
 *  2. bucket visible nodes by colour and draw each bucket with a single path,
 *  3. at high zoom draw real shapes (diamond = solar, ring = battery, square = consumer).
 * This is what keeps the map smooth when tens of thousands of markers change at once, where
 * 50k individual L.marker DOM elements would not.
 */
export class NodeLayer extends CanvasLayer {
  constructor(store, { onHover } = {}) {
    super({ pane: 'markerPane' });
    this.store = store;
    this.onHover = onHover;
    this._visible = [];
    this._frameMs = 0;
    this._frames = 0;
    this._lastHover = null;
  }

  onAdd(map) {
    super.onAdd(map);
    this._unsub = this.store.subscribe(() => this.requestDraw());
    this._onMove = (e) => this._hover(e.containerPoint);
    this._onOut = () => this._setHover(null, null);
    map.on('mousemove', this._onMove);
    map.on('mouseout', this._onOut);
  }

  onRemove(map) {
    this._unsub?.();
    map.off('mousemove', this._onMove);
    map.off('mouseout', this._onOut);
    super.onRemove(map);
  }

  /** Average paint time (ms) over the last frames; shown in the UI as render cost. */
  stats() {
    const avg = this._frames ? this._frameMs / this._frames : 0;
    return { avgFrameMs: avg, visible: this._visible.length };
  }

  draw(ctx, map, size) {
    const t0 = performance.now();
    const z = map.getZoom();
    const min = map.getPixelBounds().min;
    const margin = 12;
    const buckets = new Map();
    const visible = [];
    const now = Date.now();
    let flashing = 0;

    for (const n of this.store.nodes.values()) {
      if (n.az !== z) {
        const p = map.project([n.lat, n.lon], z);
        n.ax = p.x;
        n.ay = p.y;
        n.az = z;
      }
      const x = n.ax - min.x;
      const y = n.ay - min.y;
      if (x < -margin || y < -margin || x > size.x + margin || y > size.y + margin) continue;
      n.px = x;
      n.py = y;
      visible.push(n);
      const c = nodeColor(n);
      let b = buckets.get(c);
      if (!b) buckets.set(c, (b = []));
      b.push(n);
      if (now - n.changedAt < FLASH_MS) flashing++;
    }
    this._visible = visible;

    const r = z <= 11 ? 1.6 : z <= 13 ? 2.4 : z <= 15 ? 4 : 6;
    const shapes = z >= 14;

    for (const [color, list] of buckets) {
      ctx.fillStyle = color;
      ctx.beginPath();
      for (const n of list) {
        if (!shapes) {
          ctx.rect(n.px - r, n.py - r, r * 2, r * 2);
        } else if (n.type === 'S') {
          ctx.moveTo(n.px, n.py - r * 1.2);
          ctx.lineTo(n.px + r * 1.2, n.py);
          ctx.lineTo(n.px, n.py + r * 1.2);
          ctx.lineTo(n.px - r * 1.2, n.py);
          ctx.closePath();
        } else if (n.type === 'B') {
          ctx.moveTo(n.px + r, n.py);
          ctx.arc(n.px, n.py, r, 0, Math.PI * 2);
        } else {
          ctx.rect(n.px - r * 0.7, n.py - r * 0.7, r * 1.4, r * 1.4);
        }
      }
      ctx.fill();
    }

    // emphasise batteries that are discharging: they are the grid's response to the storm
    ctx.lineWidth = 1.5;
    ctx.strokeStyle = BATTERY_COLOR.DISCHARGING;
    ctx.beginPath();
    for (const n of visible) {
      if (n.type === 'B' && n.state === 'DISCHARGING') {
        ctx.moveTo(n.px + r * 2.2, n.py);
        ctx.arc(n.px, n.py, r * 2.2, 0, Math.PI * 2);
      }
    }
    ctx.stroke();

    // brief white flash on freshly changed nodes (only when it stays cheap)
    if (flashing > 0 && flashing < 4000) {
      ctx.strokeStyle = 'rgba(255,255,255,0.85)';
      ctx.lineWidth = 1;
      ctx.beginPath();
      for (const n of visible) {
        if (now - n.changedAt < FLASH_MS) {
          ctx.moveTo(n.px + r * 1.8, n.py);
          ctx.arc(n.px, n.py, r * 1.8, 0, Math.PI * 2);
        }
      }
      ctx.stroke();
    }
    if (flashing > 0) setTimeout(() => this.requestDraw(), 120);

    this._frameMs += performance.now() - t0;
    if (++this._frames > 120) {
      this._frameMs /= 2;
      this._frames /= 2;
    }
  }

  _hover(pt) {
    if (this._hoverRaf) return;
    this._hoverRaf = requestAnimationFrame(() => {
      this._hoverRaf = 0;
      let best = null;
      let bestD = 11 * 11;
      for (const n of this._visible) {
        const dx = n.px - pt.x;
        const dy = n.py - pt.y;
        const d = dx * dx + dy * dy;
        if (d < bestD) {
          bestD = d;
          best = n;
        }
      }
      this._setHover(best, best ? { x: best.px, y: best.py } : null);
    });
  }

  _setHover(node, pos) {
    if (node === this._lastHover) return;
    this._lastHover = node;
    this.onHover?.(node, pos);
  }
}
