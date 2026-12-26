# GridWeaver — Virtual-Thread IoT Microgrid State Engine

Java 21 (Project Loom) ingestion of thousands of IoT devices → Spring State Machine drives battery
states from live grid load → Kafka decouples ingest from processing → React + Leaflet control-room
dashboard with live markers, heatmaps, power-flow vectors and an audit event log.

```
 IoT devices ──TCP / WebSocket──▶ Virtual-thread ingest ──▶ Kafka (optional) ──▶ GridEngine
  (solar, battery, consumer)      one vthread / connection    topic keyed by       │ zone aggregation
        ▲                                                      nodeId               │ BatteryPolicy → Spring State Machine
        │  CMD,DISCHARGE / CHARGE / IDLE  (downlink on the same connection)          │ RegionalBalancer (zone A → zone B)
        └────────────────────────────────────────────────────────────────────────────┤ AuditLog (ring buffer + JSONL file)
                                                                                      ▼
                                                    DashboardHub ──WebSocket snapshot/delta──▶ React + Leaflet
```

## Quick start

**Everything in Docker** (Kafka + backend + dashboard, 10 000 simulated devices):
```bash
docker compose up --build        # open http://localhost:3000, press "Trigger storm"
```

**Without Docker** (JDK 21, Maven, Node 20+):
```bash
# backend with built-in demo fleet, no Kafka needed
cd backend && GW_DEMO_NODES=10000 mvn spring-boot:run
# dashboard
cd frontend && npm install && npm run dev        # http://localhost:5173
# or just the UI on a browser-side mock feed, no backend at all:
#   http://localhost:5173/?mock=20000
```
Real devices connect to `tcp://host:9100` (CSV lines, below) or `ws://host:8080/ws/ingest` (CSV or JSON).
Standalone fleet: `java -cp target/classes com.gridweaver.sim.Simulator --nodes=10000 --storm-at=30`.

## Modules (maps to the project brief)

| Brief module | Where |
|---|---|
| Virtual Thread Ingestion | `ingestion/TcpIngestServer` (thread-per-connection on virtual threads), `api/WsIngestHandler` (Tomcat on virtual threads, `spring.threads.virtual.enabled=true`) |
| State Machine Engine | `statemachine/BatteryStateMachineConfig` (Spring State Machine, IDLE / CHARGING / DISCHARGING / FAULT), `SpringBatteryTransitioner`, policy in `grid/BatteryPolicy` |
| Event Broker | `kafka/*` — producer keyed by nodeId (per-device ordering), batch consumer into the engine. Enable with `GW_KAFKA=true` |
| GIS Dashboard | `frontend/` — canvas node layer (50k+ markers), heatmap layer, flow/zone layer, event log |
| Regional balancing | `grid/RegionalBalancer` (greedy exporter → importer, tie-line limit, exporter keeps ≤ 70 % load) |
| Audit | `audit/AuditLog` — every transition and transfer, REST `/api/audit`, optional append-only JSONL (`AUDIT_FILE`) |

**Battery policy** (hysteresis so batteries don't flap): discharge when zone load > 80 % and SoC > 10 %;
stop below 65 % or SoC ≤ 10 %; charge when load < 50 % and SoC < 98 %; stop at ≥ 60 %. "Load" is the
*baseline* load `demand / (solar + feeder)` with batteries excluded, so reacting to load doesn't change it.
A battery that reports `fault` goes to FAULT and ignores the policy until the fault clears.

**Spring State Machine usage:** one machine per battery would cost GBs at 50k batteries, so a pool of 16
machines is shared; per event a machine is reset to the battery's current state, the event is sent, and
the result read back. Legal transitions live in one table (`BatteryTransitions`) that generates the Spring
config *and* backs the plain-Java `TableTransitioner` used in tests.

**Wire protocol** — device → server, one line per ping:
`T,nodeId,type(S|B|C),zone,lat,lon,outputKw,consumptionKw,ratedKw,soc,fault(0|1),ts`
(optionally `HELLO,nodeId` first). Server → device: `CMD,DISCHARGE|CHARGE|IDLE|FAULT`.
Dashboard WebSocket `/ws/dashboard`: one `snapshot`, then a `delta` every 250 ms (changed nodes only,
capped at 20 000/tick, plus zones, flows, metrics, new audit events).

REST: `GET /api/metrics`, `/api/zones`, `/api/nodes/{id}`, `/api/audit?kind=&node=&limit=`;
demo only: `POST /api/demo/storm?zones=AB&severity=0.9`, `/api/demo/clear`, `/api/demo/fault?count=20`.

## Tests

```bash
cd backend  && mvn test            # JUnit 5: unit + engine + real-socket + end-to-end + Spring tests
cd frontend && npm test            # node:test — store, heatmap maths, mock feed, 50k-node apply speed
scripts/concurrency-audit.sh 9000  # virtual vs platform threads, same ingest code (only needs a JDK)
```

## Measured results (sandbox: 2 vCPU, 8 GB, JDK 21, fd limit 20 000)

**Concurrency audit** — identical `TcpIngestServer`, mock fleet over real TCP, 0.5 msg/s per device:

| connections | mode | JVM threads | RSS |
|---|---|---|---|
| 9 000 | virtual | **14** | **~350 MB** |
| 9 000 | platform | 9 007 | ~725 MB |
| 4 000 | virtual | 14 | ~207 MB |
| 4 000 | platform | 4 007 | ~488 MB |

Both modes sustained the full message rate with 0 failures. Platform threads grow linearly with
connections and hit OS limits (`ulimit -u`, `vm.max_map_count`) long before 100k; virtual threads stay at
the carrier count. The sandbox's 20 000-fd limit capped the test below 50k — run
`ulimit -n 120000 && scripts/concurrency-audit.sh 50000` on your machine for the 50k / 100k numbers
(use two machines or raise ports/ephemeral range for 100k).

**Storm reaction (end-to-end test, no Kafka)** — 1 800 devices, storm hits zones A/B (solar −90 %): all
60 batteries in A/B were DISCHARGING after **155–172 ms** (two runs), healthy zones did not discharge, one audit row per
transition, power rerouted from healthy zones to A/B, devices' SoC fell (downlink command received), and
the batteries were released after the storm cleared.

**Test status in the build sandbox:** 43 backend tests of the dependency-free core (policy, transition table,
balancer, codec, audit log, engine incl. 50 000 concurrent virtual-thread ingests, 2 000 simultaneous TCP
connections, end-to-end storm) — all passed; 20 frontend logic tests — all passed.

## Not verified here (be aware)

The sandbox had no network, so Maven/npm dependencies could not be downloaded. Therefore these parts were
written carefully but **never compiled or run**: the Spring layer (State Machine wiring, Kafka producer /
consumer, WebSocket handlers, REST, `DemoService`), the two Spring tests in `backend/src/test/.../spring`,
and the whole React/Leaflet UI (the canvas layers, components, CSS). Only syntax-level checks were done on
them. Expect to fix small API/version issues on first `mvn test` / `npm run dev` — most likely candidates:
Spring State Machine 4.0 reactive calls in `SpringBatteryTransitioner`, and Leaflet canvas details. Also
not measured: Kafka throughput, UI frame rate with 50k markers (store apply of a 50k snapshot takes ~44 ms,
a 20k delta ~10 ms in Node), and anything at 50k/100k connections.

## Layout
```
backend/   Spring Boot 3.3 · Java 21 · core is plain Java (model, grid, ingestion, audit, statemachine table)
frontend/  Vite + React 18 + Leaflet 1.9 · lib/ holds the pure logic that is unit-tested
scripts/   concurrency-audit.sh
docker-compose.yml
```
