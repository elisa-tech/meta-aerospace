<!--
SPDX-License-Identifier: MIT
-->

# Development container

The repository ships a [Dev Container](https://containers.dev/) that provides
`kas` and the Yocto host packages, so you can build the layer without setting
up a build host. It works with VS Code and with any editor that implements the
Dev Containers specification.

Everything lives under [.devcontainer/](../.devcontainer/):

| Path | Purpose |
|---|---|
| `Dockerfile` | Layers the developer account and tooling on `ghcr.io/siemens/kas/kas` |
| `devcontainer.json` | Build arguments, features, mounts, volumes, editor extensions |
| `devcontainer-lock.json` | Pinned digests of the Dev Container features |
| `library-scripts/` | Image build steps (user, locale, extra packages) |
| `scripts/` | `post-create` and `post-start` hooks |

## Prerequisites

- Docker.
- VS Code with the [Dev Containers](https://marketplace.visualstudio.com/items?itemName=ms-vscode-remote.remote-containers)
  extension, or the [`devcontainer` CLI](https://github.com/devcontainers/cli).

Create the host files that are bind-mounted into the container before the first
start, otherwise Docker creates root-owned directories in their place:

```sh
mkdir -p ~/.ssh
touch ~/.gitconfig
```

`~/.gitconfig` and `~/.ssh` are mapped in, so the identity, aliases and
credentials you already use keep working. The git config is mounted
read-write: `git config --global` inside the container edits the host file.
Container bookkeeping (the `safe.directory` entry for the workspace) is written
to the system config instead.

## Getting started

From the repository root:

```sh
code .
# Command Palette -> Dev Containers: Reopen in Container
```

or, without VS Code:

```sh
devcontainer up --workspace-folder .
devcontainer exec --workspace-folder . bash
```

The first build pulls the kas image and takes a few minutes; later starts reuse
the cached image. Inside the container the workflow is the same as on a host,
except the paths are relative to the workspace:

```sh
kas build kas/cfs-sgl-qemuarm64.yml
kas build kas/fprime-sgl-qemuarm64.yml
kas shell kas/cfs-sgl-qemuarm64.yml
```

## Cache volumes

`build/`, `downloads/` and `sstate-cache/` are Docker volumes mounted inside
the workspace. The build therefore survives rebuilding the container, the
download and shared-state caches are reused across configurations, and none of
it appears in the git working tree (the paths are in `.gitignore`). To start
from scratch:

```sh
docker volume rm meta-aerospace-build meta-aerospace-downloads meta-aerospace-sstate
```

## Customizing

- **kas version** — change `KAS_VERSION` in the `build.args` block of
  `.devcontainer/devcontainer.json`. The image tag matches the kas release.
- **Editor extensions** — the list under
  `customizations.vscode.extensions`. VS Code installs them when it attaches to
  the container; the `devcontainer` CLI does not install extensions.
- **Extra packages** — add them in `.devcontainer/library-scripts/` and rebuild.
  Each script cleans its own `apt` caches, so keep new `RUN` steps doing the
  same rather than cleaning up in a later layer.

## Notes

- Bitbake refuses to run as root, so the container runs as an unprivileged
  `user` account whose UID is aligned with the host by the Dev Containers
  tooling.
- A full image build needs tens of gigabytes of free space for `build/`,
  `downloads/` and `sstate-cache/`. Check `docker system df` and
  `docker container prune` if the image build or the first `kas build` fails
  with `no space left on device`.
