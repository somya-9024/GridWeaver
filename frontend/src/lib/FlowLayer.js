import { CanvasLayer } from './CanvasLayer.js';
import { STATUS_COLOR } from './constants.js';

/**
 * Zone stability halos + labels, and animated power-flow vectors between zones.
 * Flows are drawn as curved lines with dots travelling from exporter to importer and an arrowhead;
 * line width grows with the transferred kW.
 */
export class FlowLayer extends CanvasLayer {
  constructor(store) {
    super({ pane: 'overlayPane' });
    this.store = store;
    this._t = 0;
    this._animating = false;
  }

  onAdd(map) {
    super.onAdd(map);
    this._unsub = this.store.subscribe(() => this.requestDraw());
  }

  onRemove(map) {
    this._unsub?.();
    super.onRemove(map);
  }

  draw(ctx, map) {
    const zones = this.store.zones;
    const byId = new Map(zones.map((z) => [z.zone, z]));
    const pt = (z) => map.latLngToContainerPoint([z.lat, z.lon]);
    const zoomK = Math.pow(2, map.getZoom() - 12);

    // zone halos
    for (const z of zones) {
      if (!z.lat && !z.lon) continue;
      const p = pt(z);
      const color = STATUS_COLOR[z.status] || '#94a3b8';
      const radius = Math.min(320, 70 * zoomK + 30);
      const g = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, radius);
      g.addColorStop(0, color + '44');
      g.addColorStop(1, color + '00');
      ctx.fillStyle = g;
      ctx.beginPath();
      ctx.arc(p.x, p.y, radius, 0, Math.PI * 2);
      ctx.fill();
    }

    // flow vectors
    const flows = this.store.flows;
    this._t = (this._t + 0.012) % 1;
    for (const f of flows) {
      const a = byId.get(f.from);
      const b = byId.get(f.to);
      if (!a || !b) continue;
      const p0 = pt(a);
      const p2 = pt(b);
      const mx = (p0.x + p2.x) / 2;
      const my = (p0.y + p2.y) / 2;
      const dx = p2.x - p0.x;
      const dy = p2.y - p0.y;
      const len = Math.hypot(dx, dy) || 1;
      const cx = mx - (dy / len) * len * 0.18;
      const cy = my + (dx / len) * len * 0.18;
      const w = Math.min(9, 1.5 + Math.log10(1 + f.kw) * 2);

      ctx.strokeStyle = 'rgba(56,189,248,0.55)';
      ctx.lineWidth = w;
      ctx.lineCap = 'round';
      ctx.beginPath();
      ctx.moveTo(p0.x, p0.y);
      ctx.quadraticCurveTo(cx, cy, p2.x, p2.y);
      ctx.stroke();

      ctx.fillStyle = '#e0f2fe';
      for (let i = 0; i < 5; i++) {
        const t = (this._t + i / 5) % 1;
        const q = quad(p0, { x: cx, y: cy }, p2, t);
        ctx.beginPath();
        ctx.arc(q.x, q.y, w * 0.55 + 1, 0, Math.PI * 2);
        ctx.fill();
      }
      // arrowhead at t = 0.62 pointing along the curve
      const q1 = quad(p0, { x: cx, y: cy }, p2, 0.62);
      const q2 = quad(p0, { x: cx, y: cy }, p2, 0.66);
      const ang = Math.atan2(q2.y - q1.y, q2.x - q1.x);
      ctx.save();
      ctx.translate(q2.x, q2.y);
      ctx.rotate(ang);
      ctx.fillStyle = '#38bdf8';
      ctx.beginPath();
      ctx.moveTo(0, 0);
      ctx.lineTo(-10 - w, -5 - w / 2);
      ctx.lineTo(-10 - w, 5 + w / 2);
      ctx.closePath();
      ctx.fill();
      ctx.restore();

      ctx.font = '600 11px ui-monospace, Menlo, Consolas, monospace';
      ctx.fillStyle = '#bae6fd';
      ctx.textAlign = 'center';
      ctx.fillText(`${f.kw.toFixed(0)} kW`, cx, cy - 8);
    }

    // zone badges
    ctx.textAlign = 'center';
    for (const z of zones) {
      if (!z.lat && !z.lon) continue;
      const p = pt(z);
      const color = STATUS_COLOR[z.status] || '#94a3b8';
      ctx.fillStyle = 'rgba(11,17,24,0.82)';
      ctx.strokeStyle = color;
      ctx.lineWidth = 2;
      roundRect(ctx, p.x - 34, p.y - 17, 68, 34, 8);
      ctx.fill();
      ctx.stroke();
      ctx.fillStyle = '#e5eef7';
      ctx.font = '700 12px ui-monospace, Menlo, Consolas, monospace';
      ctx.fillText(`Zone ${z.zone}`, p.x, p.y - 2);
      ctx.fillStyle = color;
      ctx.font = '600 11px ui-monospace, Menlo, Consolas, monospace';
      ctx.fillText(z.effectiveLoadPct >= 900 ? '∞' : `${z.effectiveLoadPct.toFixed(0)}%`, p.x, p.y + 11);
    }

    // keep the dots moving while there is something to animate
    if (flows.length) setTimeout(() => this.requestDraw(), 33);
  }
}

function quad(p0, c, p2, t) {
  const u = 1 - t;
  return { x: u * u * p0.x + 2 * u * t * c.x + t * t * p2.x, y: u * u * p0.y + 2 * u * t * c.y + t * t * p2.y };
}

function roundRect(ctx, x, y, w, h, r) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}
