#!/bin/sh
# Host tests for the native decoders (needs gcc + g++). Usage: tests/run_host_tests.sh
set -e
cd "$(dirname "$0")"
CPP=..; T=$(mktemp -d)
for f in $CPP/third_party/alac/ALACBitUtilities.c $CPP/third_party/alac/EndianPortable.c $CPP/third_party/alac/ag_dec.c $CPP/third_party/alac/dp_dec.c $CPP/third_party/alac/matrix_dec.c $CPP/third_party/wavpack/src/*.c; do
  gcc -w -O2 -DENABLE_DSD -DHAVE___BUILTIN_CLZ -DHAVE___BUILTIN_CTZ -DHAVE_FSEEKO -I$CPP/third_party/wavpack/include -I$CPP/third_party/wavpack/src -c "$f" -o "$T/$(basename "$f" .c).o"
done
printf '#define DR_FLAC_IMPLEMENTATION\n#include "%s/third_party/dr_flac.h"\n#define DR_WAV_IMPLEMENTATION\n#include "%s/third_party/dr_wav.h"\n' "$PWD/$CPP" "$PWD/$CPP" > "$T/impl.cpp"
g++ -std=c++20 -w -I$CPP decoder_test.cpp "$T/impl.cpp" $CPP/third_party/alac/ALACDecoder.cpp "$T"/*.o -lpthread -o "$T/decoder_test"
"$T/decoder_test" data
g++ -std=c++20 -w usb_desc_test.cpp -o "$T/usb" && "$T/usb"
g++ -std=c++20 -w resampler_test.cpp -o "$T/rs" && "$T/rs"
