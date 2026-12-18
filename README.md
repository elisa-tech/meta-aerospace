<!--
SPDX-License-Identifier: MIT
-->

# meta-aerospace

An OpenEmbedded/Yocto layer providing recipes for open-source aerospace
flight software frameworks, targeting embedded Linux — including the
ELISA [Space Grade Linux](https://elisa.tech/space-grade-linux-sig/)
(SGL) distribution.

## Contents

| Framework                     | Website                                                                          | Source                                                                | Documentation                                                  | Main recipes                                              |
| ----------------------------- | -------------------------------------------------------------------------------- | --------------------------------------------------------------------- | -------------------------------------------------------------- | --------------------------------------------------------- |
| NASA Core Flight System (cFS) | [core-flight-system](https://etd.gsfc.nasa.gov/capabilities/core-flight-system/) | [nasa/cFS](https://github.com/nasa/cFS)                               | [README.cfs.md](README.cfs.md)                                 | `cfs`, `cfs-hosttools-native`, `cfs-native-std-native`    |
| NASA F Prime                  | [fprime.jpl.nasa.gov](https://fprime.jpl.nasa.gov)                               | [nasa/fprime](https://github.com/nasa/fprime)                         | [README.fprime.md](README.fprime.md)                           | `fprime-ref`, `fprime-fpp-native`, `python3-fprime-tools` |
| ARINC 615A / 665 Data Loader  | [avionics/arinc-615a](https://git.thomas-vogt.de/avionics/arinc-615a)            | [avionics/arinc-615a](https://git.thomas-vogt.de/avionics/arinc-615a) | [docs/README.arinc-dataload.md](docs/README.arinc-dataload.md) | `arinc-615a`, `arinc-615a-native`, `arinc-dataload-image` |

Supporting recipes live in [recipes-devtools/](recipes-devtools/) and
[recipes-support/](recipes-support/) (host tools, C++/XML native extensions,
and Python modules not provided by oe-core/meta-openembedded).

## Quick start (with kas, on Space Grade Linux)

Clone this layer:

```sh
git clone <this repo> layers/meta-aerospace
```

Then build **one** of the following kas configurations, depending on the
framework you want. The cFS/F Prime builds produce `core-image-minimal` for
`qemuarm64` on top of the SGL scarthgap configuration; the ARINC demo builds
`arinc-dataload-image` for `qemuarm64` on SGL wrynose (6.0):

```sh
# NASA cFS
kas build layers/meta-aerospace/kas/cfs-sgl-qemuarm64.yml
```

```sh
# NASA F Prime
kas build layers/meta-aerospace/kas/fprime-sgl-qemuarm64.yml
```

```sh
# ARINC 615A/665 data-load demo (wrynose 6.0 — needs the wrynose branches of
# the SGL/oe layers; see the doc for the full host→QEMU-target transcript)
kas build layers/meta-aerospace/kas/arinc-dataload-wrynose-qemuarm64.yml
```

See the per-framework READMEs linked above for what gets installed and
for design notes on each set of recipes. The ARINC demo has its own guide:
[docs/README.arinc-dataload.md](docs/README.arinc-dataload.md)
(host tools, media-set build, target image, and the QEMU
host→target data-load and download transcript).

## Space Grade Linux and ELISA

This layer is developed in the context of the
[ELISA](https://elisa.tech/) Aerospace Working Group, now continued as
the [Space Grade Linux Special Interest
Group](https://elisa.tech/space-grade-linux-sig/)
([aerospace mailing list](https://lists.elisa.tech/g/aerospace),
[space-grade-linux mailing list](https://lists.elisa.tech/g/space-grade-linux)).
The SGL reference distribution lives at
[elisa-tech/meta-sgl](https://github.com/elisa-tech/meta-sgl).

## Dependencies

URI: <https://github.com/openembedded/openembedded-core.git>
branch: scarthgap

URI: <https://github.com/openembedded/meta-openembedded.git> (meta-python)
branch: scarthgap

The layer is compatible with Yocto scarthgap (5.0) for the cFS/F Prime
configurations; the ARINC 615A/665 demo additionally enables wrynose (6.0)
in `conf/layer.conf` and is covered by `kas/arinc-dataload-wrynose-qemuarm64.yml`.
The kas configurations above pull in everything required via SGL.

## Adding the meta-aerospace layer to your build

Run 'bitbake-layers add-layer meta-aerospace'

## Contributing

Please see [Contributing.md](Contributing.md) for guidelines on
submitting patches, signing off commits, and the project's development
workflow.

Maintainer: Rob Woolley <rob.woolley@windriver.com>
