# SPDX-License-Identifier: MIT

# Base image comes from the kas project itself, so the container ships the
# same kas release the layer documents. Layer only the developer experience
# on top of it (non-root user, locale, shell tooling).
ARG KAS_VERSION="5.5"
FROM ghcr.io/siemens/kas/kas:${KAS_VERSION}

ARG USERNAME="user"
ARG USER_UID="1000"
ARG USER_GID="1000"

SHELL ["/bin/bash", "-o", "pipefail", "-c"]

# The kas image runs as an unprivileged "builder" account, so switch to root
# before touching anything the image owns.
USER root

# Copy library scripts
COPY library-scripts/*.sh /tmp/library-scripts/
RUN chmod +x /tmp/library-scripts/*.sh

# Non-root user, passwordless sudo and a UTF-8 locale. Bitbake refuses to
# run as root, so the developer account is not optional here.
RUN /tmp/library-scripts/common-utils.sh

# Convenience tooling on top of the Yocto host packages kas already provides
RUN /tmp/library-scripts/yocto-tools.sh

# Helper commands wired into devcontainer.json
COPY scripts/post-create.sh /usr/local/bin/post-create
COPY scripts/post-start.sh /usr/local/bin/post-start
RUN chmod +x /usr/local/bin/post-create /usr/local/bin/post-start

# The apt caches are dropped by the library scripts that create them; cleaning
# them here would only add a whiteout layer over bytes this image still ships.
RUN rm -rf /tmp/library-scripts

USER ${USERNAME}
WORKDIR /workspaces
