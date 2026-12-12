<!--
SPDX-License-Identifier: MIT
-->

# Development container

Optional: a [Dev Container](https://containers.dev/) providing `kas` and the
Yocto host packages, so you can build without setting up a build host. Works
with VS Code and any Dev Containers-compatible editor.

## Prerequisites

- Docker
- VS Code with the [Dev Containers](https://marketplace.visualstudio.com/items?itemName=ms-vscode-remote.remote-containers)
  extension, or the [`devcontainer` CLI](https://github.com/devcontainers/cli)

Bind-mounted host files must exist before first start:

```sh
mkdir -p ~/.ssh
touch ~/.gitconfig
```

(`~/yocto/downloads` and `~/yocto/sstate-cache` are created automatically.)

## Getting started

```sh
code .
# Command Palette -> Dev Containers: Reopen in Container
```

or, without VS Code:

```sh
devcontainer up --workspace-folder .
devcontainer exec --workspace-folder . bash
kas build kas/cfs-sgl-qemuarm64.yml
```

`build/` is a plain directory in the workspace; `downloads/` and
`sstate-cache/` are shared bind mounts of `~/yocto/downloads` and
`~/yocto/sstate-cache` on the host. All three are git-ignored.

- Never share a build dir between concurrent builds (bitbake server lock,
  generated `conf/`, `tmp/`): use separate clones for parallel streams, one
  kas configuration per clone/container. On Docker Desktop, `tmp/` rides
  virtiofs and is slower.
- The `~/yocto/` caches are shared across clones/containers: don't
  `kas clean` or prune them while another build is using them.
- `DL_DIR`/`SSTATE_DIR` are pinned in `devcontainer.json`: kas only passes
  them through from the environment, otherwise bitbake defaults to
  `build/downloads|sstate-cache`.
- Host cache dirs are created by `initializeCommand` before the container
  starts; Docker `--mount` refuses missing bind sources.

## Customizing

- **kas version:** `KAS_VERSION` in `devcontainer.json` (`build.args`).
- **Extensions:** `customizations.vscode.extensions` in `devcontainer.json`.
- **Extra packages:** add them to the package lists in
  `.devcontainer/library-scripts/common-utils.sh` or `yocto-tools.sh`
  (each cleans its own apt caches) and rebuild the container.

Bitbake refuses to run as root, so the container runs as an unprivileged
`user`. A full build needs tens of gigabytes for `build/` and the caches —
check `docker system df` if a build fails with `no space left on device`.
