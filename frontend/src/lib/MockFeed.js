import { CITY_CENTER } from './constants.js';

/**
 * Browser-side stand-in for the backend: emits the same `snapshot` / `delta` messages
 * (zones, flows, audit) from a small local simulation, so the dashboard can be demoed and its
 * rendering stress-tested without Java or Kafka (`?mock=20000`). It mirrors the backend policy
 * (discharge > 80 % load, stop < 65 %, 10 % min SoC) but is only a UI aid, not the real engine.
 */
const ZONES = 'ABCDEF';
const POLICY = { dischargeAbove: 80, dischargeStopBelow: 65, minSoc: 10, chargeBelow: 50, chargeStopAbove: 60, maxSoc: 98 };
const FEEDER_PER_CONSUMER = 0.6;
const STATUS = (l) => (l >= 100 ? 'CRITICAL' : l >= 85 ? 'STRESSED' : 'STABLE');

function rng(seed) {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
}

export class MockFeed {
  constructor(onMessage, { nodes = 6000, tickMs = 250, seed = 7 } = {}) {
    this.onMessage = onMessage;
    this.count = nodes;
    this.tickMs = tickMs;
    this.rand = rng(seed);
    this.clear_ = new Array(6).fill(1);
    this.boost = new Array(6).fill(1);
    this.devices = [];
    this.auditId = 0;
    this.pendingAudit = [];
    this.lastFlows = new Map();
    this.timer = null;
  }

  start() {
    this._build();
    this.onMessage({ type: 'snapshot', ts: Date.now(), nodes: this.devices.map(tuple), ...this._zonesAndFlows(), audit: [], metrics: this._metrics(0) });
    this.timer = setInterval(() => this.tick(), this.tickMs);
  }

  stop() {
    clearInterval(this.timer);
  }

  storm(zones = 'AB', severity = 0.9) {
    for (const ch of zones.toUpperCase()) {
      const i = ZONES.indexOf(ch);
      if (i >= 0) {
        this.clear_[i] = 1 - severity;
        this.boost[i] = 1 + 0.15 * severity;
      }
    }
  }

  clear() {
    this.clear_.fill(1);
    this.boost.fill(1);
  }

  _build() {
    const r = this.rand;
    for (let i = 0; i < this.count; i++) {
      const zi = i % 6;
      const roll = Math.floor(i / 6) % 10;
      const type = roll < 3 ? 'S' : roll === 3 ? 'B' : 'C';
      const row = Math.floor(zi / 3);
      const col = zi % 3;
      const gauss = () => (r() + r() + r() + r() - 2) * 1.7;
      this.devices.push({
        id: `Z${ZONES[zi]}-${type}-${String(i).padStart(6, '0')}`,
        type,
        zone: ZONES[zi],
        zi,
        lat: CITY_CENTER[0] + 0.045 - row * 0.09 + gauss() * 0.016,
        lon: CITY_CENTER[1] - 0.075 + col * 0.075 + gauss() * 0.02,
        peak: 2.5 + r() * 3,
        base: 0.8 + r() * 1.4,
        rated: type === 'B' ? 5 : 0,
        soc: 40 + r() * 55,
        state: type === 'B' ? 'IDLE' : '',
        value: type === 'B' ? 5 : 0,
        offline: false,
        pub: -1,
        pubState: '',
      });
      const d = this.devices[i];
      d.value = type === 'S' ? d.peak : type === 'C' ? d.base : 5;
    }
  }

  tick() {
    const r = this.rand;
    const zs = ZONES.split('').map(() => ({ solar: 0, cons: 0, consumers: 0, dis: 0, chg: 0, disN: 0, chgN: 0, idle: 0, fault: 0, n: 0, lat: 0, lon: 0 }));
    for (const d of this.devices) {
      if (d.type === 'S') d.value = d.peak * this.clear_[d.zi] * (0.9 + 0.2 * r());
      else if (d.type === 'C') d.value = d.base * this.boost[d.zi] * (0.85 + 0.3 * r());
      const z = zs[d.zi];
      z.n++;
      z.lat += d.lat;
      z.lon += d.lon;
      if (d.type === 'S') z.solar += d.value;
      else if (d.type === 'C') { z.cons += d.value; z.consumers++; }
    }
    // battery policy (baseline load excludes batteries, like the backend)
    const base = zs.map((z) => { const sup = z.solar + z.consumers * FEEDER_PER_CONSUMER; return sup > 0 ? (z.cons / sup) * 100 : 0; });
    const dtH = (this.tickMs / 3_600_000) * 60;
    for (const d of this.devices) {
      if (d.type !== 'B') continue;
      if (d.state === 'DISCHARGING') d.soc = Math.max(0, d.soc - (5 * dtH) / 13.5 * 100);
      if (d.state === 'CHARGING') d.soc = Math.min(100, d.soc + (5 * dtH) / 13.5 * 100);
      const load = base[d.zi];
      let next = d.state;
      const needs = load > POLICY.dischargeAbove && d.soc > POLICY.minSoc;
      if (d.state === 'IDLE') next = needs ? 'DISCHARGING' : load < POLICY.chargeBelow && d.soc < POLICY.maxSoc ? 'CHARGING' : 'IDLE';
      else if (d.state === 'CHARGING') next = needs ? 'DISCHARGING' : load >= POLICY.chargeStopAbove || d.soc >= POLICY.maxSoc ? 'IDLE' : 'CHARGING';
      else if (d.state === 'DISCHARGING') next = load < POLICY.dischargeStopBelow || d.soc <= POLICY.minSoc ? 'IDLE' : 'DISCHARGING';
      if (next !== d.state) {
        this.pendingAudit.push({
          id: ++this.auditId, ts: Date.now(), kind: 'TRANSITION', nodeId: d.id, zone: d.zone, from: d.state, to: next,
          event: next === 'DISCHARGING' ? 'START_DISCHARGE' : next === 'CHARGING' ? 'START_CHARGE' : 'GO_IDLE',
          loadPct: Math.round(load * 10) / 10, soc: Math.round(d.soc * 10) / 10,
          message: `grid_load ${load.toFixed(1)}% (mock)`,
        });
        d.state = next;
        d.pub = -2; // force publish
      }
      const z = zs[d.zi];
      if (d.state === 'DISCHARGING') { z.dis += d.rated; z.disN++; }
      else if (d.state === 'CHARGING') { z.chg += d.rated; z.chgN++; }
      else z.idle++;
    }
    this._zs = zs;
    const changed = [];
    for (const d of this.devices) {
      const key = d.type === 'B' ? d.soc : d.value;
      const thr = d.type === 'B' ? 1 : 0.1;
      if (d.pub === -2 || Math.abs(key - d.pub) >= thr) { d.pub = key; changed.push(tuple(d)); }
    }
    const zf = this._zonesAndFlows();
    this._auditFlows(zf.flows);
    const audit = this.pendingAudit;
    this.pendingAudit = [];
    this.onMessage({ type: 'delta', ts: Date.now(), nodes: changed, ...zf, audit, metrics: this._metrics(changed.length) });
  }

  _zonesAndFlows() {
    const zs = this._zs || ZONES.split('').map((_, i) => {
      const z = { solar: 0, cons: 0, consumers: 0, dis: 0, chg: 0, disN: 0, chgN: 0, idle: 0, fault: 0, n: 0, lat: 0, lon: 0 };
      for (const d of this.devices) if (d.zi === i) {
        z.n++; z.lat += d.lat; z.lon += d.lon;
        if (d.type === 'S') z.solar += d.value; else if (d.type === 'C') { z.cons += d.value; z.consumers++; } else z.idle++;
      }
      return z;
    });
    let zones = zs.map((z, i) => {
      const feeder = z.consumers * FEEDER_PER_CONSUMER;
      const demand = z.cons + z.chg;
      const supply = z.solar + feeder + z.dis;
      const baseline = (z.cons / Math.max(1e-9, z.solar + feeder)) * 100;
      const eff = supply > 0 ? (demand / supply) * 100 : 999;
      return {
        zone: ZONES[i], lat: z.n ? z.lat / z.n : 0, lon: z.n ? z.lon / z.n : 0, nodes: z.n,
        solarKw: r1(z.solar), demandKw: r1(demand), batteryDischargeKw: r1(z.dis), feederKw: r1(feeder), supplyKw: r1(supply),
        loadPct: r1(baseline), effectiveLoadPct: r1(eff), transferInKw: 0, transferOutKw: 0,
        discharging: z.disN, charging: z.chgN, idle: z.idle, fault: z.fault, status: STATUS(eff),
      };
    });
    const flows = balance(zones);
    zones = zones.map((z) => {
      let inn = 0, out = 0;
      for (const f of flows) { if (f.to === z.zone) inn += f.kw; if (f.from === z.zone) out += f.kw; }
      if (!inn && !out) return z;
      const supply = z.supplyKw + inn - out;
      const eff = supply > 0 ? (z.demandKw / supply) * 100 : 999;
      return { ...z, supplyKw: r1(supply), effectiveLoadPct: r1(eff), transferInKw: inn, transferOutKw: out, status: STATUS(eff) };
    });
    return { zones, flows };
  }

  _auditFlows(flows) {
    const now = new Map(flows.map((f) => [`${f.from}>${f.to}`, f.kw]));
    const push = (from, to, kw, msg) => this.pendingAudit.push({ id: ++this.auditId, ts: Date.now(), kind: 'BALANCE', nodeId: null, zone: `${from}>${to}`, from, to, event: 'TRANSFER', loadPct: 0, soc: kw, message: msg });
    for (const [k, kw] of now) {
      const old = this.lastFlows.get(k);
      if (old === undefined || Math.abs(kw - old) > Math.max(10, old * 0.25)) { const [a, b] = k.split('>'); push(a, b, kw, `transfer ${kw} kW from zone ${a} to zone ${b}`); }
    }
    for (const [k] of this.lastFlows) if (!now.has(k)) { const [a, b] = k.split('>'); push(a, b, 0, `transfer zone ${a} -> zone ${b} stopped`); }
    this.lastFlows = now;
  }

  _metrics(changed) {
    return {
      activeConnections: this.count, peakConnections: this.count, messages: 0, engineRatePerSec: Math.round(this.count / 2),
      transitions: this.auditId, nodes: this.count, tickMicros: 300, heapUsedMb: 0, jvmThreads: 0, virtualThreads: true,
      kafka: false, dashboards: 1, mock: true, changed,
    };
  }
}

const r1 = (v) => Math.round(v * 10) / 10;
const tuple = (d) => [d.id, d.type, d.zone, round5(d.lat), round5(d.lon), d.state, Math.round(d.value * 100) / 100, Math.round(d.soc * 10) / 10, d.offline ? 1 : 0];
const round5 = (v) => Math.round(v * 100000) / 100000;

/** Same greedy algorithm as RegionalBalancer.java. */
export function balance(zones, c = { target: 85, exporterMax: 70, tie: 0.3, min: 5 }) {
  const imp = [];
  const exp = [];
  for (const z of zones) {
    if (z.demandKw <= 0) continue;
    const need = z.demandKw / (c.target / 100) - z.supplyKw;
    if (z.effectiveLoadPct > c.target && need >= c.min) { imp.push({ z, rem: need }); continue; }
    const spare = Math.min(z.supplyKw - z.demandKw / (c.exporterMax / 100), z.supplyKw * c.tie);
    if (spare >= c.min) exp.push({ z, rem: spare });
  }
  imp.sort((a, b) => b.rem - a.rem);
  exp.sort((a, b) => b.rem - a.rem);
  const flows = [];
  for (const i of imp) for (const e of exp) {
    if (i.rem < c.min) break;
    if (e.rem < c.min) continue;
    const kw = Math.min(i.rem, e.rem);
    flows.push({ from: e.z.zone, to: i.z.zone, kw: r1(kw) });
    i.rem -= kw; e.rem -= kw;
  }
  return flows;
}
