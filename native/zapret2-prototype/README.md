# Z2 offline packet probe
Independent C99 prototype, not nfqws2 and not a DPI bypass engine. No upstream code imported. No APK integration, sockets, threads or TUN ownership.
Upstream docs/LICENSE.txt is MIT (bol-van, 2016–2026); preserve notices on import. Linux dependencies include netfilter_queue, nfnetlink, mnl, zlib, Lua/LuaJIT; Android target links log. Audit each dependency separately before distribution.
Host: cmake -S . -B build && cmake --build build && ctest --test-dir build --output-on-failure
NDK: cmake -S . -B build-android -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 && cmake --build build-android
Repeat for x86_64; execute Android test binary on matching device. ABI builds not yet verified.
Parser rejects truncated packets, IPv4 fragments and unsupported IPv6 extension headers (unsupported classification); does not validate checksums or implement forwarding.
