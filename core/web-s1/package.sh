#!/bin/sh
set -eu
cd "$(dirname "$0")"
../../gradlew -p . -Pengine -q "$@" compileProductionExecutableKotlinJs
sh compile-signal.sh
node package.cjs
node verify-signal.cjs
if [ -n "${CHROME:-}" ]; then
    "$CHROME" --headless --disable-background-networking --no-first-run \
        --user-data-dir="$(mktemp -d)" --dump-dom "file://$PWD/engine-test.html" > build/engine-test.html
    grep -F '<pre id="result">PASS 14</pre>' build/engine-test.html
fi
