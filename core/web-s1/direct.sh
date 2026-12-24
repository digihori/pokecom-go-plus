#!/bin/sh
set -eu
cd "$(dirname "$0")"
../../gradlew -p . -Pengine -Pdirect -q "$@" compileProductionExecutableKotlinJs
sh compile-signal.sh
sh compile-signal.sh direct
S1_DIRECT=1 node package.cjs
node verify-direct.cjs
