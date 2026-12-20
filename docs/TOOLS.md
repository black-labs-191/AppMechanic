# Engineering integrations • Phase 1 review

This is a selection guide for future adapters. Only the Android build tools, Git, Python test/preview generator and the existing Android APIs are active in this project. The registry exposes working app actions only. No new third-party executable is bundled in the APK.

The review used the installed Android 35 build tools, upstream repository metadata and selected license files. Direct access to developer.android.com returned HTTP 403 from the workspace. The SDK documentation links below are references to check when integrating. License labels are a starting point, not legal clearance. Recheck the exact artifact, bundled components, redistribution conditions and notices before shipping.

| Technology | Capability and proposed boundary | License or review gate |
| --- | --- | --- |
| [Android SDK](https://developer.android.com/tools), [ADB](https://developer.android.com/tools/adb), [NDK](https://developer.android.com/ndk) | Build-tools 35 runs on Linux CI. ADB needs user-approved device pairing. Keep native builds on a host with a pinned NDK. | SDK terms, separate component notices. Do not redistribute tool binaries by default. |
| [Android Studio](https://developer.android.com/studio) | Optional desktop debugger, profiler and emulator for owned source projects | IDE distribution and plugin licenses vary |
| [Gradle](https://github.com/gradle/gradle), [CMake](https://github.com/Kitware/CMake) | Future isolated build workers. Treat build scripts and dependency hooks as executable. | Apache-2.0 and BSD-3-Clause |
| [Git](https://git-scm.com/about/free-and-open-source), [Python](https://github.com/python/cpython), [Node](https://github.com/nodejs/node) | Checkout, preview packaging and potential future JS build workers. Never pass AI text to a shell. | GPLv2, PSF license and MIT plus bundled notices, respectively |
| [LLVM and Clang](https://github.com/llvm/llvm-project) | Optional native build and diagnostics toolchain on a host | Apache-2.0 with LLVM exceptions |
| [Apktool](https://github.com/iBotPeaches/Apktool), [JADX](https://github.com/skylot/jadx), [smali](https://github.com/JesusFreke/smali) | Candidates for offline, authorized resource and code comprehension. Source recovery can be incomplete. No runtime link to the Android bridge. | Apache-2.0 for the first two. Resolve fork and module licenses for smali and baksmali before evaluation. |
| [Termux](https://github.com/termux/termux-app), [Shizuku](https://github.com/RikkaApps/Shizuku), [App Manager](https://github.com/MuntashirAkon/AppManager) | External Android projects. No root or delegated service required for Phase 1. Optional privileges need separate user grants and a reviewed API. | GPLv3 only with component exceptions, Apache-2.0 and GPL-3.0-or-later respectively |
| [Ghidra](https://github.com/NationalSecurityAgency/ghidra), [radare2](https://github.com/radareorg/radare2), [Rizin](https://github.com/rizinorg/rizin) | Desktop candidates for offline diagnostics of owned native code. Avoid privileged app embedding. | Apache-2.0, mostly LGPLv3 with exceptions, and LGPL-3.0 respectively. Review plugins separately. |
| [BusyBox](https://busybox.net/license.html) | Not needed for current file operations | GPLv2. Avoid redistribution without compliance review. |
| [Docker](https://docs.docker.com/engine/), [MobSF](https://github.com/MobSF/Mobile-Security-Framework-MobSF) | Future isolated build or defensive assessment service, only after explicit consent to upload. Containers alone are insufficient for untrusted builds. | Engine components and Desktop terms differ. MobSF is GPL-3.0. |

## Placement and validation

- Android handles document access, in-memory edits, the resource index, design previews, local preferences and export. The optional text assistant uses a separate HTTPS connection. It has no build, signing, storage or shell authority.
- Desktop and Linux CI build this studio with ECJ, D8, AAPT2, zipalign and apksigner. Run `./setup.sh && ./build.sh && ./test.sh` on Linux. Windows developers can use a Linux environment such as WSL2. Native Windows compilation and WSL2 have not been validated.
- Later workers need declared inputs, tool versions, CPU and memory quotas, cancellation, isolated scratch storage, no default credentials, restricted network access, and a structured artifact manifest. Separate signing from untrusted builds. Test adapters on public fixtures before handling user data.
