/**
 * Client-side mirror of the grid. Applies the backend's `snapshot` / `delta` messages
 * (see DashboardHub.java) into a Map of node objects and keeps the small zone / flow / metrics /
 * audit blocks. Pure JS, no React or Leaflet, so it can be unit-tested with `node --test`.
 *
 * Node wire format: [id, type(S|B|C), zone, lat, lon, state, valueKw, soc, offline(0|1)]
 */
export class GridStore {
  constructor({ auditMax = 3000 } = {}) {
    this.auditMax = auditMax;
    this.nodes = new Map();
    this.zones = [];
    this.flows = [];
    this.metrics = {};
    this.audit = [];
    this.lastAuditId = 0;
    this.lastTs = 0;
    this.latencyMs = 0;
    this.version = 0;
    this.messages = 0;
    this._listeners = new Set();
    this._summary = null;
    this._summaryVersion = -1;
  }

  subscribe(fn) {
    this._listeners.add(fn);
    return () => this._listeners.delete(fn);
  }

  applyMessage(msg, now = Date.now()) {
    if (!msg || (msg.type !== 'snapshot' && msg.type !== 'delta')) return;
    if (msg.type === 'snapshot') {
      this.nodes.clear();
      this.audit = [];
      this.lastAuditId = 0;
    }
    for (const t of msg.nodes || []) this._upsert(t, now);
    if (msg.zones) this.zones = msg.zones;
    if (msg.flows) this.flows = msg.flows;
    if (msg.metrics) this.metrics = msg.metrics;
    this._appendAudit(msg.audit || []);
    if (msg.ts) {
      this.lastTs = msg.ts;
      this.latencyMs = Math.max(0, now - msg.ts);
    }
    this.messages++;
    this.version++;
    for (const fn of this._listeners) fn(this);
  }

  _upsert(t, now) {
    const id = t[0];
    let n = this.nodes.get(id);
    if (!n) {
      n = { id, type: t[1], changedAt: 0 };
      this.nodes.set(id, n);
    }
    n.zone = t[2];
    n.lat = t[3];
    n.lon = t[4];
    n.state = t[5];
    n.value = t[6];
    n.soc = t[7];
    n.offline = t[8] === 1;
    n.changedAt = now;
  }

  _appendAudit(events) {
    for (const e of events) {
      if (e.id > this.lastAuditId) {
        this.audit.push(e);
        this.lastAuditId = e.id;
      }
    }
    if (this.audit.length > this.auditMax) {
      this.audit.splice(0, this.audit.length - this.auditMax);
    }
  }

  /** Merge older history fetched over REST (newest-first or any order); ignores duplicates. */
  mergeHistory(events) {
    const have = new Set(this.audit.map((e) => e.id));
    const extra = events.filter((e) => !have.has(e.id));
    if (!extra.length) return 0;
    this.audit = [...this.audit, ...extra].sort((a, b) => a.id - b.id).slice(-this.auditMax);
    this.version++;
    for (const fn of this._listeners) fn(this);
    return extra.length;
  }

  /** Counts for the legend / header; memoised per version. */
  summary() {
    if (this._summaryVersion === this.version && this._summary) return this._summary;
    const s = {
      total: this.nodes.size,
      solar: 0,
      solarLow: 0,
      consumers: 0,
      batteries: 0,
      offline: 0,
      IDLE: 0,
      CHARGING: 0,
      DISCHARGING: 0,
      FAULT: 0,
    };
    for (const n of this.nodes.values()) {
      if (n.offline) s.offline++;
      if (n.type === 'S') {
        s.solar++;
        if (n.value < 0.6) s.solarLow++;
      } else if (n.type === 'C') {
        s.consumers++;
      } else {
        s.batteries++;
        if (s[n.state] !== undefined) s[n.state]++;
      }
    }
    this._summary = s;
    this._summaryVersion = this.version;
    return s;
  }

  totals() {
    let solar = 0, demand = 0, supply = 0, discharge = 0;
    for (const z of this.zones) {
      solar += z.solarKw;
      demand += z.demandKw;
      supply += z.supplyKw;
      discharge += z.batteryDischargeKw;
    }
    return { solar, demand, supply, discharge };
  }
}
