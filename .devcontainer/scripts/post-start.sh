#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Runs on every container start.
set -euo pipefail

# downloads/ and sstate-cache/ are host bind mounts (~/yocto/...); build/
# is a plain directory in the workspace. Docker creates missing mount
# roots as root, so the first start may need a chown before the
# unprivileged user can write.
for dir in downloads sstate-cache build; do
    if [ ! -d "${dir}" ]; then
        mkdir -p "${dir}" 2>/dev/null || sudo mkdir -p "${dir}"
    fi
    if [ ! -w "${dir}" ]; then
        sudo chown -R "$(id -u):$(id -g)" "${dir}"
    fi
done

if ! command -v kas >/dev/null 2>&1; then
    echo "ERROR: kas is not on PATH in this container." >&2
    exit 1
fi
