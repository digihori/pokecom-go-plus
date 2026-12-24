#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p build
../../gradlew -p . -q "$@" probeJvm compileDevelopmentExecutableKotlinJs > build/jvm.txt
node -e 'const start = performance.now(); require("./build/js/packages/sharp-s1/kotlin/sharp-s1.js"); console.error("Node ms", performance.now() - start, "max RSS KiB", process.resourceUsage().maxRSS)' > build/node.txt
test "$(wc -l < build/jvm.txt)" -eq 21
cmp build/jvm.txt build/node.txt
if [ -n "${CHROME:-}" ]; then
    profile=$(mktemp -d)
    "$CHROME" --headless --disable-background-networking --no-first-run \
        --user-data-dir="$profile" --dump-dom "file://$PWD/index.html" > build/browser.html
    node -e '
        const fs = require("node:fs");
        const html = fs.readFileSync("build/browser.html", "utf8");
        const result = html.match(/<pre id="result"[^>]*>([^<]*)<\/pre>/);
        if (!result || result[1] !== fs.readFileSync("build/jvm.txt", "utf8")) process.exit(1);
    '
    echo "Chrome matched JVM"
fi
echo "14 BASIC models, S2 stream and 6 S1 BIN cases matched on JVM and Node.js"
