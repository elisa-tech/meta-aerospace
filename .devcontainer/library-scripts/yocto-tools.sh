#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Convenience tooling for working on this layer. The Yocto host packages and
# kas itself already come from the base image; nothing here is required to
# build an image.
set -euo pipefail

apt-get update -y
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    file \
    jq \
    shellcheck \
    tree \
    unzip

# Same-layer cleanup: see common-utils.sh.
apt-get clean
rm -rf /var/lib/apt/lists/*
