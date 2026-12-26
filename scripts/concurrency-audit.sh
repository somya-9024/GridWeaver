#!/usr/bin/env bash
# Concurrency audit: the SAME TCP ingest code on virtual threads vs platform threads, driven by
# the mock IoT fleet. Prints server RSS, heap and JVM thread count for each mode.
#
#   scripts/concurrency-audit.sh [nodes]        (default 9000; raise `ulimit -n` for more)
#
# Needs only a JDK 21 (no Maven): it compiles the dependency-free core with javac.
set -euo pipefail
NODES="${1:-9000}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
trap 'kill $(jobs -p) 2>/dev/null || true; rm -rf "$OUT"' EXIT

javac -d "$OUT/classes" $(find "$ROOT/backend/src/main/java/com/gridweaver/"{model,ingestion,sim,bench} -name '*.java')

need=$(( NODES + 512 ))
if [ "$(ulimit -n)" -lt "$need" ]; then
  ulimit -n "$need" 2>/dev/null || echo "WARN: could not raise ulimit -n to $need (current $(ulimit -n))"
fi

run_mode() {
  local mode="$1" port="$2"
  java -Xmx1g -cp "$OUT/classes" com.gridweaver.bench.StandaloneIngest --mode="$mode" --port="$port" --report-sec=4 >"$OUT/srv-$mode.log" 2>&1 &
  local sp=$!
  sleep 2
  java -Xmx1g -cp "$OUT/classes" com.gridweaver.sim.Simulator --port="$port" --nodes="$NODES" --interval-ms=2000 --rate=3000 >"$OUT/sim-$mode.log" 2>&1 </dev/null &
  local cp=$!
  sleep $(( 12 + NODES / 1000 * 2 ))
  echo "== $mode threads, $NODES connections =="
  grep STAT "$OUT/srv-$mode.log" | tail -1
  tail -1 "$OUT/sim-$mode.log"
  kill $cp $sp 2>/dev/null || true
  wait $cp $sp 2>/dev/null || true
}

run_mode virtual 9201
run_mode platform 9202
