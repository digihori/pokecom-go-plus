#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p build
if [ -z "${WASM_CLANG:-}" ]; then
    for compiler in "$HOME"/.konan/dependencies/llvm-16.0.0-*/bin/clang; do
        if [ -x "$compiler" ]; then WASM_CLANG=$compiler; break; fi
    done
fi
"${WASM_CLANG:-clang}" --target=wasm32 -O3 -msimd128 -mbulk-memory -ffp-contract=off -fno-builtin -nostdlib \
  -Wl,--no-entry -Wl,--strip-all -Wall -Werror "${1:-signal}.c" -o "build/${1:-signal}.wasm"
