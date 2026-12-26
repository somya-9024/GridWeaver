import { useMemo, useState } from 'react';
import { auditToCsv, fmtTime } from '../lib/format.js';

const KINDS = ['ALL', 'TRANSITION', 'BALANCE', 'SYSTEM'];
const SHOW = 300;

function download(name, text, type) {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.click();
  URL.revokeObjectURL(url);
}

/** Audit trail of every battery transition, regional transfer and system note. */
export default function EventLog({ store, onSelectNode }) {
  const [kind, setKind] = useState('ALL');
  const [q, setQ] = useState('');
  const [paused, setPaused] = useState(false);
  const [frozen, setFrozen] = useState(null);
  const [busy, setBusy] = useState(false);

  const source = paused && frozen ? frozen : store.audit;
  const rows = useMemo(() => {
    const needle = q.trim().toLowerCase();
    const out = [];
    for (let i = source.length - 1; i >= 0; i--) {
      const e = source[i];
      if (kind !== 'ALL' && e.kind !== kind) continue;
      if (needle && !`${e.nodeId} ${e.zone} ${e.from} ${e.to} ${e.event} ${e.message}`.toLowerCase().includes(needle)) continue;
      out.push(e);
    }
    return out;
  }, [source, source.length, kind, q]); // eslint-disable-line react-hooks/exhaustive-deps

  const togglePause = () => {
    setFrozen(paused ? null : [...store.audit]);
    setPaused(!paused);
  };

  const loadHistory = async () => {
    setBusy(true);
    try {
      const r = await fetch('/api/audit?limit=3000');
      store.mergeHistory(await r.json());
    } catch (e) {
      console.error(e);
    }
    setBusy(false);
  };

  return (
    <section className="panel log">
      <h2>
        Event log
        <span className="sub">{store.audit.length.toLocaleString()} events · audit trail</span>
        <span className="spacer" />
        <input className="search" placeholder="filter node / zone / text" value={q} onChange={(e) => setQ(e.target.value)} />
        <div className="seg small">
          {KINDS.map((k) => (
            <button key={k} className={kind === k ? 'on' : ''} onClick={() => setKind(k)}>{k === 'ALL' ? 'All' : k[0] + k.slice(1).toLowerCase()}</button>
          ))}
        </div>
        <button className="btn small" onClick={togglePause}>{paused ? '▶ Resume' : '⏸ Pause'}</button>
        <button className="btn small" disabled={busy} onClick={loadHistory}>History</button>
        <button className="btn small" onClick={() => download('gridweaver-audit.csv', auditToCsv(rows), 'text/csv')}>CSV</button>
        <button className="btn small" onClick={() => download('gridweaver-audit.json', JSON.stringify(rows, null, 2), 'application/json')}>JSON</button>
      </h2>
      <div className="log-scroll">
        <table>
          <thead>
            <tr><th>#</th><th>Time</th><th>Kind</th><th>Node</th><th>Zone</th><th>Transition</th><th>Load</th><th>SoC</th><th>Reason</th></tr>
          </thead>
          <tbody>
            {rows.slice(0, SHOW).map((e) => (
              <tr key={e.id} className={`k-${e.kind}`}>
                <td className="mono dim">{e.id}</td>
                <td className="mono">{fmtTime(e.ts)}</td>
                <td><span className={`tag-${e.kind}`}>{e.kind}</span></td>
                <td className="mono">
                  {e.nodeId ? <a href="#!" onClick={(ev) => { ev.preventDefault(); onSelectNode(e.nodeId); }}>{e.nodeId}</a> : '–'}
                </td>
                <td className="mono">{e.zone || '–'}</td>
                <td className="mono">{e.from ? `${e.from} → ${e.to}` : '–'}</td>
                <td className="mono">{e.kind === 'TRANSITION' && e.loadPct ? `${e.loadPct}%` : ''}</td>
                <td className="mono">{e.kind === 'TRANSITION' ? `${e.soc}%` : e.kind === 'BALANCE' ? `${e.soc} kW` : ''}</td>
                <td className="dim">{e.message}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {rows.length === 0 && <div className="empty">no events yet</div>}
        {rows.length > SHOW && <div className="empty">showing newest {SHOW} of {rows.length.toLocaleString()} — export CSV/JSON for the full trail</div>}
      </div>
    </section>
  );
}
