#!/usr/bin/env bash
# Reports planner accuracy per category against the running backend.
#
#   ./evals/run.sh                  # uses whatever planner the backend has
#   SCHEDULER_LLM_API_KEY=... ...   # start the backend with a key for the real model
#
# With no key the backend uses the deterministic fake, so this measures the
# fake, not a model. The README says so, and so does the output below.
set -uo pipefail

BASE="${SCHEDULER_URL:-http://localhost:8080}"
CASES="$(dirname "$0")/cases.json"

if ! curl -sf "$BASE/api/tasks" >/dev/null; then
	echo "Backend not reachable at $BASE. Start it with docker compose up." >&2
	exit 1
fi

python - "$BASE" "$CASES" <<'PY'
import json, sys, urllib.request
from collections import defaultdict

base, path = sys.argv[1], sys.argv[2]
cases = json.load(open(path))
totals, hits = defaultdict(int), defaultdict(int)
failures = []

for c in cases:
    body = json.dumps({"text": c["input"]}).encode()
    req = urllib.request.Request(base + "/api/plan", body,
                                 {"content-type": "application/json"})
    got = json.load(urllib.request.urlopen(req))["outcome"]
    totals[c["category"]] += 1
    if got == c["expect"]:
        hits[c["category"]] += 1
    else:
        failures.append((c["id"], c["expect"], got))

print(f"\n{'category':<14}{'accuracy':>12}")
print("-" * 26)
for cat in sorted(totals):
    print(f"{cat:<14}{hits[cat]}/{totals[cat]:<10}")
print("-" * 26)
print(f"{'TOTAL':<14}{sum(hits.values())}/{sum(totals.values())}")

if failures:
    print("\nmisses:")
    for id_, want, got in failures:
        print(f"  {id_}: expected {want}, got {got}")
PY
