#!/usr/bin/env bash
# Builds the Dih Client mod for the host and runs the end-to-end asset override test twice:
# once against a fake game linked normally (PLT/JUMP_SLOT imports) and once built with -fno-plt
# (GOT/GLOB_DAT imports). Both are linked with -z now, like Android's linker always binds.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:-$here/../build-host-test}"
rm -rf "$out" && mkdir -p "$out/plt" "$out/noplt" "$out/work"

cc -shared -fPIC -O1 -o "$out/libfakeandroid.so" "$here/fake_android.c"
for variant in plt noplt; do
  flags=""
  [ "$variant" = noplt ] && flags="-fno-plt"
  cc -shared -fPIC -O1 $flags -Wl,-z,now -Wl,-z,relro -o "$out/$variant/libminecraftpe.so" \
     "$here/fake_game.c" -L"$out" -lfakeandroid -Wl,-rpath,"$out"
done

cmake -S "$here/.." -B "$out/mod" -DCMAKE_BUILD_TYPE=Debug -DCMAKE_CXX_FLAGS="-fsanitize=address,undefined" \
      -DCMAKE_SHARED_LINKER_FLAGS="-fsanitize=address,undefined -L$out -Wl,-rpath,$out" >/dev/null
cmake --build "$out/mod" >/dev/null
c++ -std=c++17 -O1 -fsanitize=address,undefined -o "$out/dih_mod_test" "$here/test_main.cpp" -ldl

status=0
for variant in plt noplt; do
  echo "######## fake game built with: $variant"
  LD_LIBRARY_PATH="$out" "$out/dih_mod_test" "$out/work/$variant" "$out/$variant" "$out/mod/libdihclient.so" || status=1
done
exit $status
