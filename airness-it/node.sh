#!/usr/bin/env sh
# Runs a diagnostic script with exactly the Node the toolchain manifest pins, which the toolchain installs.
set -eu
repository="$(cd "$(dirname "$0")/.." && pwd)"
exec sh "${repository}/.airness/toolchain.sh" run node "$@"
