import { STATUS_COLOR } from '../lib/constants.js';
import { fmtKw, fmtPct } from '../lib/format.js';

export default function ZonePanel({ store }) {
  const zones = store.zones;
  const t = store.totals();
  return (
    <section className="panel">
      <h2>
        Grid zones
        <span className="sub">
          {fmtKw(t.solar)} solar · {fmtKw(t.demand)} demand
        </span>
      </h2>
      <div className="zones">
        {zones.length === 0 && <div className="empty">waiting for data…</div>}
        {zones.map((z) => {
          const color = STATUS_COLOR[z.status] || '#94a3b8';
          const pct = Math.min(130, z.effectiveLoadPct);
          return (
            <div className="zone" key={z.zone} style={{ borderLeftColor: color }}>
              <div className="zone-head">
                <b>Zone {z.zone}</b>
                <span className="chip" style={{ background: color + '22', color }}>{z.status}</span>
                <span className="mono load" style={{ color }}>{fmtPct(z.effectiveLoadPct)}</span>
              </div>
              <div className="bar">
                <div className="bar-fill" style={{ width: `${(pct / 130) * 100}%`, background: color }} />
                <div className="bar-mark" style={{ left: `${(80 / 130) * 100}%` }} title="battery discharge threshold (80%)" />
              </div>
              <div className="zone-grid mono">
                <span>☀ {fmtKw(z.solarKw)}</span>
                <span>⚡ {fmtKw(z.demandKw)}</span>
                <span title="discharging / charging / idle / fault">
                  🔋 {z.discharging}↓ {z.charging}↑ {z.idle}· {z.fault > 0 ? `${z.fault}✕` : ''}
                </span>
                {z.transferInKw > 0 && <span className="in">⇦ {fmtKw(z.transferInKw)}</span>}
                {z.transferOutKw > 0 && <span className="out">⇨ {fmtKw(z.transferOutKw)}</span>}
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}
