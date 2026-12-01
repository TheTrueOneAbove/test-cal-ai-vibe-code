#!/usr/bin/env bash
# App -> mod end to end: builds the native mod for the host, lets the Kotlin DihModBuilder package
# it (exactly as the app does) with GSR + a shader pack, installs the result like LeviLauncher and
# checks that the fake game is served the app's files.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
out="${1:-$here/../build-host-test}"
"$here/run_host_test.sh" "$out" >/dev/null 2>&1 || { echo "host test failed; run run_host_test.sh"; exit 1; }
(cd "$repo" && ./gradlew :core:test --tests 'com.mcpegsr.core.DihModBuilderTest.writeEndToEndFixture' \
   -Ddih.e2e.lib="$out/mod/libdihclient.so" -Ddih.e2e.out="$out/e2e" -q --no-daemon)
test -f "$out/e2e/mods/dih-client/dih.cfg"
echo "--- dih.cfg written by the app builder:"; cat "$out/e2e/mods/dih-client/dih.cfg"
DIH_E2E_DIR="$out/e2e" LD_LIBRARY_PATH="$out" "$out/dih_mod_test" "$out/work" "$out/plt" "$out/mod/libdihclient.so"
