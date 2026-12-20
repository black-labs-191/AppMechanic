# AppMechanic cloud setup

The environment draft was locked. The proposed settings below go with the source archive. The archive excludes generated output, dependency caches and signing keys.

## install_script

```bash
set -eu
cd /workspace/AppMechanic
./setup.sh
```

## start_skill

Use the existing /workspace/AppMechanic checkout. Each task is isolated. Do not create a Git worktree unless explicitly requested. Run ./setup.sh if .sdk is missing, then ./build.sh and ./test.sh from /workspace/AppMechanic. Expect the debug APK in out/AppMechanic.apk, verified APK v2/v3 signatures, JVM checks and mobile UI test completion. No persistent service is required. The Python Playwright suite uses installed Chromium, an ephemeral local server and simulated Android and AI responses. For device validation with an authorized Android 8+ test device, install that APK and follow the README sample popup workflow. Do not assume device or live OpenAI access.
