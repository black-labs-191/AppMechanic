# Engineering integrations

## Android and PC tools in 1.6

- Open **App builder** and choose **New**. Edit the controls or JSON and use **Test project** for schema, reachability, repeated titles, missing labels and basic color warnings. **Run native preview** starts the renderer used by the generated application. Long press a control to select it for editing. A visual copy from Live designer transfers a flat list of supported controls. Image references become text and buttons start as counters.
- **Build APK** requires confirmation. The app snapshots the source, puts the private runtime DEX, its own AAPT2 manifest and the project into a fresh archive, and signs using an Android Keystore development key. The AOSP [apksig library](https://android.googlesource.com/platform/tools/apksig/) verifies the v2 signature and certificate. Android checks the generated package ID, activity and absence of requested permissions. Export through Files. **Versions** rechecks the SHA-256 before export or source restore. This is a development workflow. Each app uses studio.local plus its project ID and version code 1. Duplicate to assign a different ID. Signing keys are nonportable. Export project files before uninstalling.
- **Desktop companion** exports AppMechanic-PC.jar. Run `java -jar AppMechanic-PC.jar` on a computer with Java 17+ and a graphical session. For terminal validation use `java -jar AppMechanic-PC.jar --check project.json`. Build in an interactive terminal with `java -jar AppMechanic-PC.jar --build project.json developer.p12 result.apk`. Supply a single-key development keystore with matching store and key passwords. An Android build with a different signing key cannot be updated in place by the PC build. The companion uses the same Java schema and packager, bundled apksig classes from verified SDK 35 (Apache 2.0) and [JSON-java 20250517](https://github.com/stleary/JSON-java) (public domain). No private keys are embedded.
- **Workflow builder** supports studio.steps/1 JSON. Top-level fields are format, name and steps. Each step contains op, a, b and scope. Scope is all or screen. Use accent, background, recolor, rename, scale, replace, heading, add or require. The editor restricts each import to 32 data operations. There is no executable plugin interface. Checkpoints protect the prior project before applying a reviewed proposal.
- **Split packages** indexes unencrypted ZIP-based sets up to 512 MiB and 512 APK entries. **Package checks** compares original files with an independently selected APK. It reads up to 20,000 files, 256 MiB expanded, with a 2 MiB report limit. Duplicate bytes are uncompressed totals. Review results in context. A valid signature does not establish safety.
- **Device lab** only reads standard Android metrics. Build alerts are off by default. Test or enable them with explicit Android notification permission where required. It never requests notification listener access.
- **AI & commands** accepts local instructions or an optional reviewed project request. Provider requests send the prompt and the complete visual JSON (up to 12,000 characters) to the selected service. Keep secrets out of projects. Proposed edits must pass validation and preserve project identity. Approval to build is separate.


## Executable integrations in 1.5

Run on a private Linux computer for trusted, authorized sources. This worker has local user access and provides no OS sandbox for hostile files. Use an isolated disposable VM for third-party tooling. Review the applicable SDK terms before installation. The APK contains no desktop tools. Setup checks repository-pinned downloads. Java 21, Python 3.11+, Git, binutils, curl, zip, unzip and the existing Android build prerequisites are needed.

```sh
./setup.sh --engineering
./build.sh
python3 engineering/worker.py --tools
python3 engineering/worker.py --source engineering/fixtures/journal --catalog > catalog.json
# Open catalog.json in Tools → Source builds. Review and export build-plan.json.
python3 engineering/worker.py --source engineering/fixtures/journal --plan build-plan.json
# After reviewing the printed plan, approve a new execution.
python3 engineering/worker.py --source engineering/fixtures/journal --plan build-plan.json --approve
python3 engineering/worker.py --history
python3 engineering/worker.py --restore JOB_ID --to NEW_FOLDER
python3 engineering/worker.py --analyze-build JOB_ID
python3 engineering/worker.py --inspect SIGNED.apk --smali
python3 engineering/worker.py --elf LIBRARY.so
python3 engineering/device.py out/jobs/JOB_ID --serial emulator-5554 --variant modified --approve-install
```

Without approval a build prints its plan and exits with a denial. For asynchronous use add `--enqueue` to an approved build, then run `--drain` on the same private host. Request cancellation with `--cancel JOB_ID`. Monitor out/jobs/JOB_ID/result.json. Never share write access to the queue. The emulator command changes the selected disposable emulator and may update its app data. It requires ADB platform-tools, a booted Android emulator and a compatible SDK. Inspect session folders for foreground UI evidence.

Choose the actual module, src/main or app/src/main with AndroidManifest.xml, explicit package, min SDK 21–35, declared activities, res/, Java 8 or Kotlin and optional assets. The snapshot covers this source set only, up to 4,096 files and 64 MiB. Build scripts are never run. No Gradle dependency resolution, manifest merging, JNI packaging, libraries, product flavors, styled or localized value edits. Do not use this source path to reconstruct arbitrary installed APKs. Catalogs include layout attributes and local tool information. Keep them private. Only reviewed named values and the prompt can be sent to the selected AI service.

| Local adapter | Operation verified or gate | Scope |
| --- | --- | --- |
| SDK 35, AAPT2, ECJ, D8, Dexdump, Zipalign, APKSigner | Compile and link XML, emit classes and DEX, inspect manifest and DEX, align, debug sign, validate package, activities, requested default values, certificate and archive | Debug key only |
| [Kotlin 2.1.21](https://github.com/JetBrains/kotlin) | K2 compiler and stdlib feed D8 in Pulse | Apache 2.0, separate Maven dependencies in engineering/dependencies.lock |
| Apktool 2.11.1 and JADX 1.5.2 | Decode XML and reconstruct Java from the worker's verified modified APK | Apache 2.0 projects. Recovered source can differ or fail to compile |
| [smali and baksmali 2.5.2](https://github.com/JesusFreke/smali) | Disassemble primary DEX, assemble a separate check file and compare class sets | BSD license for these CLI tools, separate dependency licenses. No equivalence claim |
| [Bundletool 1.18.1](https://github.com/google/bundletool) | AAPT2 protobuf conversion, base module generation, build and validate unsigned AAB | Apache 2.0. No Play upload or release signing |
| GNU readelf, Git | ELF header and section readout, worker repository HEAD | Host executables, GNU binutils GPLv3+, Git GPLv2. No repository writes |
| ADB | Device-state probe and approved launch with package and screen assertions | Linux emulator gate only. SDK platform-tools terms |

Gradle, NDK, Shizuku, Termux, MobSF and Ghidra are pending. Android permissions or service grants, environment provisioning, isolation, tool-specific licensing review and independent tests remain required. The historical research tables below are not lists of executable operations.


## From emulator to source

Run engineering/device.py as above. For each successful launch its session folder contains a screenshot and UI Automator hierarchy. If the catalog with the PNG fits 1 MiB, open capture.json in Tools → Source builds → Open catalog. Outlined controls navigate to bound XML resources by package and unique Android ID. Repeated IDs, properties set by code, invisible views, nondefault XML and custom rendering may have no match. The screenshot is static and reflects the emulator at capture time. Edits update the separate reconstruction. Use the matching verified/source directory for a modified session or verified/backup for an original session when approving the next plan. Use only disposable test data because the captured screen can include system UI.

## AI provider adapters

In Android Source builds choose a provider, review up to 32 selected and screen-bound values and the instruction, then enter a model ID and key in the native confirmation dialog. API usage can incur fees. OpenAI uses Responses, Claude uses Messages, Gemini uses generateContent, and Qwen international, DeepSeek and OpenRouter use chat completions. Compatible accepts a user-entered HTTPS chat completions URL with a trusted certificate, JSON response support and optional bearer key. A self-hosted Ollama server needs such a gateway. Plain HTTP is refused. Keys are per request. The user approves previewing a proposed draft, exporting the plan, building and installing separately. Model and endpoint access, real provider output, billing, fallback, credential persistence and orchestration remain unverified or pending. Tests exercise payload and completion parsing, invalid provider, insecure URLs, refusals and stale or invalid edit references. No remote model credentials are bundled.

## Historical research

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

## Adapter registry and selection gates

Priority follows the earliest phase where each tool may be needed. Host denotes a separate Linux worker, with Windows evaluation where the distribution supports it. Host tools are candidates for remote adapters only after the isolation and consent gates. Android denotes local operation with no implicit remote access. No runtime permissions are granted by this document.

| Priority and candidate | Execution platform and prerequisites | Intended scope, permissions and proposed test | Limits and dependency review |
| --- | --- | --- | --- |
| 1 · [AAPT2](https://developer.android.com/tools/aapt2), [zipalign](https://developer.android.com/tools/zipalign), [apksigner](https://developer.android.com/tools/apksigner), [D8](https://developer.android.com/tools/d8) | Linux SDK 35, platform jar, JDK | Build workspace and private debug key. Compile, align, verify and compare downloaded studio artifact | SDK terms. Current CI only, no binaries shipped with app |
| 2 · Android PackageManager, SAF, ADB, Shizuku, App Manager | Android package visibility or picker grants. ADB uses paired host. Shizuku needs an installed authorized service | Compare visible package results on Android 8 and 11+, denied grants, split fixture and revoked pairing | Private data excluded. Elevated development profiles need separate user approval and API review |
| 3 · Apktool, JADX, [Google smali and baksmali](https://github.com/google/smali) | Host JVM with read-only fixture and scratch storage | Evaluate resource inventory and owned-code comprehension on a known build, compare with original sources | Resource and code fidelity varies. Mixed notices for smali modules need manual review |
| 5 · [bundletool](https://github.com/google/bundletool), Gradle, [Maven](https://github.com/apache/maven), [OpenJDK](https://github.com/openjdk/jdk), [Kotlin](https://github.com/JetBrains/kotlin) | Host JDK, SDK, pinned dependency mirror and worker cache | Isolated source builds with permission to write artifacts. Verify outputs, variant, ABI and clean repeat build | Apache-2.0 for bundletool, Maven and Kotlin compiler project with dependency notices. OpenJDK GPLv2 with applicable Classpath exceptions |
| 5 · NDK, CMake, LLVM, Clang, [GCC](https://gcc.gnu.org/) | Host toolchain, SDK, ABI sysroot | Native compile and cross-ABI fixture checks. No worker signing secrets | Current NDK uses Clang. GCC for separate host projects only, GPLv3+ with component exceptions |
| 7 · Git, Python, Node.js, Termux, BusyBox | Host processes, optional external Android environment | Scoped development workspace and explicitly authorized commands. Verify timeout, cleanup and denied paths | Never assume a POSIX environment or runtime exists on Android. Dependency hooks need isolation |
| 7 · Ghidra, radare2, Rizin, [GNU readelf and objdump](https://www.gnu.org/software/binutils/), [LLVM object tools](https://llvm.org/docs/CommandGuide/llvm-readobj.html) | Host desktop or headless worker, native binaries, JDK for Ghidra | Read-only ELF headers and section reports on own builds. Cross-check ABI and lengths with compiler output | GNU binutils GPLv3+. Bound parser resources. For local hex preview prefer an internal paged byte reader without external executable |
| 7 · [AndroidX Test](https://github.com/android/android-test), Android Studio and SDK debugging | Android test application plus approved host or emulator | Instrument debug variants only, check test result serialization and permission denial | AndroidX Test Apache-2.0. Emulator images, IDEs and device access are separate dependencies |
| 7 · MobSF, [Dependency-Check](https://github.com/dependency-check/DependencyCheck), [ORT](https://github.com/oss-review-toolkit/ort) | Isolated Linux service or JVM worker with cached data | Opt-in reports for owned fixtures, dependency inventory and notices. Check offline data age, false positives and redaction | Both JVM tools Apache-2.0. Third-party databases and network services have additional terms |
| 9 · [Moby](https://github.com/moby/moby), [Podman](https://github.com/podman-container-tools/podman) | Linux hosts with private image store, per-job identity, quotas and external isolation | Ephemeral workers. Verify no cross-job reads, credential leakage or orphaned storage | Apache-2.0 projects. Docker Desktop terms separate. Do not expose host runtime sockets to projects |

**Maintenance and sizing.** GitHub metadata for the following repositories was checked during the Phase 1 review. None was marked archived. That signal does not establish support commitments. An empty or ambiguous license field requires upstream file-level review. Release support for SDK, IDE, GNU and standalone distributions must be confirmed at selection. Memory and disk requirements are unmeasured except for the current local tools described in FOUNDATION.md. Before enabling each adapter, record the exact distribution and notices, installed bytes, cold and warm peak memory, scratch and cache high-water marks on small and large fixtures. Reject jobs without a matching measured worker profile.

| Repository | Last push date returned by GitHub | Repository license signal |
| --- | --- | --- |
| [iBotPeaches/Apktool](https://github.com/iBotPeaches/Apktool) | 2026-12-14 | Apache-2.0 |
| [skylot/jadx](https://github.com/skylot/jadx) | 2026-12-14 | Apache-2.0 |
| [google/smali](https://github.com/google/smali) | 2026-12-18 | NOASSERTION |
| [google/bundletool](https://github.com/google/bundletool) | 2025-12-15 | Apache-2.0 |
| [gradle/gradle](https://github.com/gradle/gradle) | 2026-12-20 | Apache-2.0 |
| [termux/termux-app](https://github.com/termux/termux-app) | 2026-12-19 | NOASSERTION |
| [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) | 2025-06-18 | Apache-2.0 |
| [MuntashirAkon/AppManager](https://github.com/MuntashirAkon/AppManager) | 2026-11-03 | NOASSERTION |
| [NationalSecurityAgency/ghidra](https://github.com/NationalSecurityAgency/ghidra) | 2026-12-17 | Apache-2.0 |
| [radareorg/radare2](https://github.com/radareorg/radare2) | 2026-12-20 | NOASSERTION |
| [rizinorg/rizin](https://github.com/rizinorg/rizin) | 2026-12-20 | LGPL-3.0 |
| [llvm/llvm-project](https://github.com/llvm/llvm-project) | 2026-12-20 | NOASSERTION |
| [git/git](https://github.com/git/git) | 2026-12-20 | NOASSERTION |
| [python/cpython](https://github.com/python/cpython) | 2026-12-20 | NOASSERTION |
| [nodejs/node](https://github.com/nodejs/node) | 2026-12-20 | NOASSERTION |
| [openjdk/jdk](https://github.com/openjdk/jdk) | 2026-12-20 | GPL-2.0 |
| [JetBrains/kotlin](https://github.com/JetBrains/kotlin) | 2026-12-20 | Review required |
| [gcc-mirror/gcc](https://github.com/gcc-mirror/gcc) | 2026-12-20 | GPL-2.0 |
| [Kitware/CMake](https://github.com/Kitware/CMake) | 2026-12-20 | BSD-3-Clause |
| [apache/maven](https://github.com/apache/maven) | 2026-12-20 | Apache-2.0 |
| [moby/moby](https://github.com/moby/moby) | 2026-12-18 | Apache-2.0 |
| [podman-container-tools/podman](https://github.com/podman-container-tools/podman) | 2026-12-20 | Apache-2.0 |
| [MobSF/Mobile-Security-Framework-MobSF](https://github.com/MobSF/Mobile-Security-Framework-MobSF) | 2026-12-13 | GPL-3.0 |
| [dependency-check/DependencyCheck](https://github.com/dependency-check/DependencyCheck) | 2026-12-18 | Apache-2.0 |
| [oss-review-toolkit/ort](https://github.com/oss-review-toolkit/ort) | 2026-12-18 | Apache-2.0 |
| [android/ndk](https://github.com/android/ndk) | 2026-12-01 | Review required |
| [android/android-test](https://github.com/android/android-test) | 2026-12-18 | Apache-2.0 |

## Version 1.4 execution update

Android uses PackageManager, a MAIN/LAUNCHER visibility query and the document picker. It lists packages visible in the current profile. Apps → App details opens an installed base APK, creates a project copy or exports an original base file, JSON report or complete split ZIP. ZIP entries are generated locally and recorded with size and SHA-256 in package.json. The ZIP is archival. Studio edits only the base. System settings handles OS actions. No package-wide visibility permission, elevated access or private data access is requested.

On Linux after ./setup.sh and ./build.sh, run `python3 engineering/worker.py --check`, then review engineering/change.json. Run `python3 engineering/worker.py --approve` for the controlled Studio Card source build. The worker uses ECJ, AAPT2, D8, zipalign, apksigner and dexdump. It emits a unique result.json and publishes the pair of APKs and inspection files in verified/ only after both validate. SIGINT/SIGTERM cancels work and temporary outputs are discarded. It runs with the local user's rights on trusted sample sources, without a network service or sandbox for arbitrary code. Additional third-party adapters remain pending.

The browser preview packages the real local AppMechanic APK, which can be extracted through Package → App details. It never enumerates a phone. Android and browser share a bounded read-only DEX viewer. The Studio Card editor exports a typed recipe, not a shell command. Pass it to `python3 engineering/worker.py --plan studio-card.json --approve`. The worker accepts only the fixed project ID and operation, a short greeting and a hex color. The built-in native preview inflates trusted application resources and runs a button listener. Actual install checks run separately via ADB on a disposable API 34 emulator.

The optional Studio Card suggestion uses either the OpenAI Responses API or DeepSeek chat completions. Confirm the endpoint, model and values in the native prompt. A separate provider account with valid access is required and charges may apply. No credential is saved. Other text edits continue to use OpenAI only. No provider executes build commands. Apktool, JADX, Smali/Baksmali and Bundletool adapters are still under evaluation.
