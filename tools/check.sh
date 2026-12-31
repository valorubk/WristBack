#!/bin/sh
# Check requirements and the Android build without connecting to a device.
set -eu
cd "$(dirname "$0")/.."
if ! command -v openspec >/dev/null 2>&1; then
    echo "需要 OpenSpec CLI。安装方法见 openspec/README.md。" >&2
    exit 1
fi
openspec validate --all --strict --no-interactive
openspec validate --archived --strict --no-interactive
./gradlew -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false "$@" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug \
    :app:testPersonalUnitTest :app:lintPersonal :app:assemblePersonal
