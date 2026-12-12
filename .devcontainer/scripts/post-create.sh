#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Runs once, the first time the container is created.
set -euo pipefail

# The workspace is bind-mounted from the host, so git sees ownership changes
# whenever the container UID differs from the host UID. The system config is
# used on purpose: ~/.gitconfig is the host file, bind-mounted read-write, and
# container bookkeeping has no business landing in it.
sudo git config --system --add safe.directory "$(pwd)"

cat <<'EOM'

meta-aerospace development container (kas)

  kas is on PATH and the Yocto host packages are installed.
  Bitbake refuses to run as root; this container runs as an unprivileged user.

  Build an image, for example:

    kas build kas/cfs-sgl-qemuarm64.yml
    kas build kas/fprime-sgl-qemuarm64.yml

  Build output lands in build/, downloads in downloads/ and the shared state
  cache in sstate-cache/. All three are container volumes, so they survive a
  rebuild of the container and stay out of the git tree.

EOM

if command -v kas >/dev/null 2>&1; then
    printf 'kas version: %s\n' "$(kas --version | head -n 1)"
fi
