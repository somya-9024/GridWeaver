import { useState } from 'react';

/**
 * Scenario buttons. With a real backend they call POST /api/demo/*; with the in-browser mock feed
 * they drive the MockFeed directly.
 */
export default function Controls({ mockFeedRef, layers, setLayers, heatMode, setHeatMode, summary }) {
  const [msg, setMsg] = useState('');
  const [zones, setZones] = useState('AB');
  const [severity, setSeverity] = useState(0.9);

  const call = async (path, local) => {
    const feed = mockFeedRef.current;
    if (feed) {
      local(feed);
      setMsg('mock feed: done');
      return;
    }
    try {
      const r = await fetch(path, { method: 'POST' });
      const j = await r.json();
      setMsg(r.ok ? 'sent' : j.error || `HTTP ${r.status}`);
    } catch (e) {
      setMsg(String(e));
    }
  };

  return (
    <section className="panel">
      <h2>Scenario</h2>
      <div className="row">
        <label>
          zones
          <input value={zones} maxLength={6} onChange={(e) => setZones(e.target.value.toUpperCase().replace(/[^A-F]/g, ''))} />
        </label>
        <label>
          severity {Math.round(severity * 100)}%
          <input type="range" min="0.1" max="1" step="0.05" value={severity} onChange={(e) => setSeverity(+e.target.value)} />
        </label>
      </div>
      <div className="row">
        <button className="btn danger" onClick={() => call(`/api/demo/storm?zones=${zones}&severity=${severity}`, (f) => f.storm(zones, severity))}>
          ⛈ Trigger storm
        </button>
        <button className="btn" onClick={() => call('/api/demo/clear', (f) => f.clear())}>☀ Clear sky</button>
        <button className="btn" onClick={() => call('/api/demo/fault?count=20', () => {})}>⚠ Fault 20 batteries</button>
      </div>
      {msg && <div className="hint">{msg}</div>}

      <h2 className="mt">Layers</h2>
      <div className="row wrap">
        {[['nodes', 'Nodes'], ['heat', 'Heatmap'], ['flows', 'Flows & zones']].map(([k, label]) => (
          <label key={k} className="check">
            <input type="checkbox" checked={layers[k]} onChange={(e) => setLayers({ ...layers, [k]: e.target.checked })} />
            {label}
          </label>
        ))}
      </div>
      <div className="seg" role="group" aria-label="Heatmap mode">
        {[['net', 'Net balance'], ['gen', 'Generation'], ['cons', 'Consumption']].map(([k, label]) => (
          <button key={k} className={heatMode === k ? 'on' : ''} onClick={() => setHeatMode(k)}>{label}</button>
        ))}
      </div>

      <h2 className="mt">Legend</h2>
      <ul className="legend">
        <li><i className="dia" style={{ background: '#fbbf24' }} />Solar producing <span>{summary.solar - summary.solarLow}</span></li>
        <li><i className="dia" style={{ background: '#ef4444' }} />Solar dropped <span>{summary.solarLow}</span></li>
        <li><i style={{ background: '#2dd4bf' }} />Consumer <span>{summary.consumers}</span></li>
        <li><i className="dot" style={{ background: '#60a5fa' }} />Battery idle <span>{summary.IDLE}</span></li>
        <li><i className="dot" style={{ background: '#22c55e' }} />Battery charging <span>{summary.CHARGING}</span></li>
        <li><i className="dot ring" style={{ background: '#e879f9' }} />Battery discharging <span>{summary.DISCHARGING}</span></li>
        <li><i className="dot" style={{ background: '#ef4444' }} />Battery fault <span>{summary.FAULT}</span></li>
        <li><i style={{ background: '#64748b' }} />Offline <span>{summary.offline}</span></li>
      </ul>
    </section>
  );
}
