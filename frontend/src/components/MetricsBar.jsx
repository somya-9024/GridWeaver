import { fmtInt } from '../lib/format.js';

const Chip = ({ label, value, tone }) => (
  <div className={`metric ${tone || ''}`}>
    <span className="metric-label">{label}</span>
    <span className="metric-value mono">{value}</span>
  </div>
);

export default function MetricsBar({ store, status, renderStats }) {
  const m = store.metrics;
  const s = store.summary();
  return (
    <header className="topbar">
      <div className="brand">
        <svg width="26" height="26" viewBox="0 0 32 32" aria-hidden="true">
          <rect width="32" height="32" rx="7" fill="#101b27" stroke="#1f2d3b" />
          <path d="M16 4 8 18h6l-2 10 12-16h-7z" fill="#fbbf24" />
        </svg>
        <div>
          <h1>GridWeaver</h1>
          <div className="tag">microgrid state engine</div>
        </div>
        <span className={`status ${status}`}>{status === 'live' ? '● LIVE' : status === 'mock' ? '● MOCK FEED' : status === 'offline' ? '● OFFLINE' : '● CONNECTING'}</span>
      </div>
      <div className="metrics">
        <Chip label="devices" value={fmtInt(m.activeConnections ?? s.total)} />
        <Chip label="msgs/s" value={fmtInt(m.engineRatePerSec)} />
        <Chip label="transitions" value={fmtInt(m.transitions)} />
        <Chip label="tick" value={m.tickMicros != null ? `${(m.tickMicros / 1000).toFixed(1)} ms` : '–'} />
        <Chip label="ui latency" value={`${fmtInt(store.latencyMs)} ms`} tone={store.latencyMs > 1000 ? 'bad' : store.latencyMs > 500 ? 'warn' : 'ok'} />
        <Chip label="paint" value={renderStats ? `${renderStats.avgFrameMs.toFixed(1)} ms` : '–'} tone={renderStats && renderStats.avgFrameMs > 33 ? 'warn' : 'ok'} />
        <Chip label="jvm threads" value={m.jvmThreads ? fmtInt(m.jvmThreads) : '–'} />
        <Chip label="heap" value={m.heapUsedMb ? `${fmtInt(m.heapUsedMb)} MB` : '–'} />
        <Chip label="threads" value={m.virtualThreads === undefined ? '–' : m.virtualThreads ? 'virtual' : 'platform'} tone={m.virtualThreads ? 'ok' : 'warn'} />
        <Chip label="kafka" value={m.kafka === undefined ? '–' : m.kafka ? 'on' : 'off'} />
      </div>
    </header>
  );
}
