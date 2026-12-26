export const fmtInt = (v) => (v == null ? '–' : Math.round(v).toLocaleString('en-US'));
export const fmtKw = (v) => (v == null ? '–' : Math.abs(v) >= 1000 ? `${(v / 1000).toFixed(2)} MW` : `${v.toFixed(1)} kW`);
export const fmtPct = (v) => (v == null ? '–' : v >= 900 ? '∞' : `${v.toFixed(0)}%`);

export function fmtTime(ts) {
  const d = new Date(ts);
  const p = (n, w = 2) => String(n).padStart(w, '0');
  return `${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}.${p(d.getMilliseconds(), 3)}`;
}

export function auditToCsv(rows) {
  const head = ['id', 'time', 'kind', 'node', 'zone', 'from', 'to', 'event', 'loadPct', 'soc', 'message'];
  const esc = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const lines = rows.map((e) =>
    [e.id, new Date(e.ts).toISOString(), e.kind, e.nodeId, e.zone, e.from, e.to, e.event, e.loadPct, e.soc, e.message]
      .map(esc)
      .join(','),
  );
  return [head.join(','), ...lines].join('\n');
}
