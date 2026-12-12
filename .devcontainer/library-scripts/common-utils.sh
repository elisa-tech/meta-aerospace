#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Create the unprivileged developer account and a UTF-8 locale inside the
# kas base image. Runs as root during the image build.
set -euo pipefail

: "${USERNAME:?USERNAME build arg is required}"
USER_UID="${USER_UID:-1000}"
USER_GID="${USER_GID:-1000}"

if ! getent group "${USERNAME}" >/dev/null; then
    groupadd --gid "${USER_GID}" "${USERNAME}"
fi

if ! getent passwd "${USERNAME}" >/dev/null; then
    useradd \
        --uid "${USER_UID}" \
        --gid "${USER_GID}" \
        --create-home \
        --shell /bin/bash \
        "${USERNAME}"
fi

apt-get update -y
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    ca-certificates \
    less \
    vim-tiny

# Yocto requires a UTF-8 locale; the base image has none generated.
echo "en_US.UTF-8 UTF-8" >/etc/locale.gen
locale-gen
update-locale LANG=en_US.UTF-8

# Passwordless sudo so post-start can fix ownership of the cache volumes.
echo "${USERNAME} ALL=(ALL) NOPASSWD:ALL" >"/etc/sudoers.d/90-${USERNAME}"
chmod 0440 "/etc/sudoers.d/90-${USERNAME}"

# Drop the apt caches in the layer that created them. Cleaning them in a later
# RUN only paints a whiteout over the bytes; this layer keeps its size.
apt-get clean
rm -rf /var/lib/apt/lists/*
