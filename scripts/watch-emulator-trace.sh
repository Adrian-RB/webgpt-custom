#!/usr/bin/env bash
# Owner-controlled, local sanitized trace only. Never stream unrestricted logcat.
set -euo pipefail
if [[ $# -ne 2 ]]; then echo "Usage: bash scripts/watch-emulator-trace.sh EMULATOR_SERIAL OUTPUT.jsonl" >&2; exit 2; fi
serial=$1
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo "Expected emulator serial" >&2; exit 2; }
adb -s "$serial" get-state >/dev/null
# -T 1 includes last existing entry, then follows; start before launching the app.
adb -s "$serial" logcat -v raw -T 1 WebGPTTrace:I '*:S' | python3 -u -c '
import json,sys
for line in sys.stdin:
    try: row=json.loads(line)
    except ValueError: continue
    if isinstance(row,dict) and isinstance(row.get("sequence"),int) and isinstance(row.get("counts"),dict):
        print(json.dumps(row,separators=(",",":")),flush=True)
' | tee "$2"
