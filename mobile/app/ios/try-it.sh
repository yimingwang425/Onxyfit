#!/bin/bash
# Installs the app on a simulated iPhone, opens it, and reads what is on the screen: try-it.sh <App.app>
set -euo pipefail
app=$1
phone=$(xcrun simctl list devices available -j | python3 -c "
import json, sys
print(next(d['udid'] for ds in json.load(sys.stdin)['devices'].values() for d in ds if d['name'].startswith('iPhone')))")
xcrun simctl boot "$phone"
xcrun simctl bootstatus "$phone" -b
xcrun simctl install "$phone" "$app"
xcrun simctl launch "$phone" app.onyxfit

cat > "${TMPDIR:-/tmp}/read.swift" <<'S'
import Foundation
import Vision
let ask = VNRecognizeTextRequest()
try VNImageRequestHandler(url: URL(fileURLWithPath: CommandLine.arguments[1])).perform([ask])
print((ask.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: " | "))
S
# a simulated phone in a busy box is slow: look again for a while
for i in $(seq 1 12); do
  sleep 10
  xcrun simctl io "$phone" screenshot "screen.png" 2>/dev/null
  text=$(swift "${TMPDIR:-/tmp}/read.swift" screen.png || true)
  echo "$i: $text"
  if grep -q "Get started" <<<"$text"; then exit 0; fi
done
echo "The first screen did not come up"
exit 1
