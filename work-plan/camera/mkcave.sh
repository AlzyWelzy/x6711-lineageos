#!/bin/bash
# builds cave.bin + cave.sym from cave.s
cd "$(dirname "$0")"; set -e
clang --target=aarch64-linux-android -c cave.s -o cave.o
ld.lld -Ttext=0x3b13a0 --defsym=prop=0x40c7f --defsym=property_get_bool=0x3ae6d0 --defsym=startDeviceInterface=0x14f158 --defsym=torch_ret=0x152554 --defsym=find=0x3ad8f0 -e hook_start cave.o -o cave.elf
llvm-objcopy -O binary -j .text cave.elf cave.bin
llvm-nm cave.elf | grep hook_ > cave.sym; rm cave.o; cat cave.sym; stat -c '%s bytes' cave.bin
{ echo '# made by mkcave.sh from cave.s: entry points, then the machine code'; cat cave.sym; echo code; od -An -v -tx1 cave.bin | tr -d ' \n' | fold -w 96; echo; } > cave.txt   # what patch-cameraserver.py reads
