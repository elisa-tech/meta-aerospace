<!--
SPDX-License-Identifier: MIT
-->

# ARINC 615A/665 data loading demo on SGL

This guide describes what the ARINC 615A/665 data-loading demo shows, how the
host and target components fit together, and how to reproduce it on the minimal
SGL `musl` image for `qemuarm64` (wrynose 6.0 baseline), with expected output
snippets.

## 1. What is demonstrated, and why it matters

- **ARINC 615A Upload (host→target)** — the host pushes a file set into a
  directory the target advertised (`./UPLOAD` relative to `/var/lib/arinc-615a`,
  overwritten via `std::ios::trunc` in `StreamFile`). The opposite
  direction is the Operator Defined Download below; `MediaDefined Download`
  exists but is not used by the demo.
- **ARINC 665 media-set packaging** — the payload is a media set compiled from
  a minimal `media-set.xml` (one file, one load, one hardware position) and
  registered in an ARINC 665 Media Set Manager directory.
- **ARINC 615A Operator Defined Download (target→host)** — the host asks the
  target which files it offers (the target lists every regular file under
  `./DOWNLOAD`, keyed by file name) and downloads `hook.log`, which carries the
  same `HOOK:` lines the hook prints on the target.
- **Post-upload target hook** — on `Completed`
  uploads, the target THA executes `upload_complete_hook` directly via
  `fork()`/`execv()` to checksum the received files and stage them under
  `INSTALLED/<target-id>/`.

The demo is deliberately trivial at the file level (`hello.txt`): the only
thing under test is the protocol plus the packaging.

1. The **target image** ships a placeholder `hello.txt` at
   `/var/lib/arinc-615a/UPLOAD/hello.txt` (content `PLACEHOLDER`, never
   "Hello World"). The QEMU console shows `cat` before the transfer.
2. On the **host**, `arinc_665_media_set_compiler` builds a media set from a
   minimal `media-set.xml` packaging `hello.txt` containing `Hello World\n`.
3. The host runs `arinc_615a_operation -c Upload -a <target-ip> -i ABCDEF_123
-d <media-set-dir> --media-set-pn <pn> -f <load-header-file>`; the target's
   `arinc_615a_test_tha` receives the file into `./UPLOAD/hello.txt`.
4. The console shows `cat` after — now `Hello World` — plus `sha256sum` on
   both sides. "No error on the host" is not acceptance; the bytes on the
   target are.
5. The host runs `arinc_615a_operation -c OpDownload --download-all`; the
   target offers `hook.log`, and the host writes it under
   `--download-base-directory`. The downloaded `hook.log` matches the `HOOK:`
   lines the hook printed after the Upload.

## 2. Context / block diagram

```mermaid
flowchart LR
    subgraph HOST["Build host (native sysroot)"]
        COMP["arinc_665_media_set_compiler\n-f media-set.xml -s src -d out -n DEMO"]
        OP["arinc_615a_operation\n-c Targets/Find/Information/Upload"]
        SRC["/tmp/demo-src/hello.txt\n'Hello World'"]
        MS["/tmp/demo-media-set\nDEMO/MEDIUM_001/\nhello.txt, HELLO.LUH,\nLOADS.LUM, FILES.LUM"]
        SRC --> COMP --> MS
        MS --> OP
        DLH["/tmp/demo665/download/\nDNLD_DATA_ABCDEF_123_*/hook.log"]
    end
    subgraph QEMU["QEMU qemuarm64 (musl + BusyBox image)"]
        THA["arinc_615a_test_tha\nFIND responder :1001/udp\nTFTP server :59/udp\nUpload handler → ./UPLOAD/"]
        CWD["/var/lib/arinc-615a\n(CWD — ./UPLOAD resolves here)"]
        PH["UPLOAD/hello.txt\nPLACEHOLDER → Hello World"]
        HOOK["upload-complete-hook.sh\nsha256sum + cat + cp"]
        INST["INSTALLED/ABCDEF_123/hello.txt"]
        DLD["DOWNLOAD/\nhook.log"]
        THA --> CWD --> PH
        THA -- "finished(Completed)" --> HOOK --> INST
        HOOK -- "HOOK: lines" --> DLD
        THA -- "OpDownload: offers files from" --> DLD
    end
    OP -- "FIND 1001/udp\n(unicast -a, broadcast is NOT forwarded)" --> THA
    OP -- "load-list WRQ → target :59/udp" --> THA
    OP -- "OpDownload answer WRQ → target :59/udp" --> THA
    THA -- "file RRQ ← host TFTP server\n(guest→host, no forward needed)" --> OP
    THA -- "download files WRQ → host TFTP server\n(guest→host, no forward needed)" --> DLH
```

Notes:

- Host side = `arinc-615a-native` output: `arinc_615a_operation`,
  `arinc_615a_download_request_file` + 8 `arinc_665_*` tools. No Qt (GUI
  targets self-skip), no daemon.
- Target side = `arinc-615a` output: `arinc_615a_test_tha` + the same CLI
  surface for on-target inspection, plus the JSON template at
  `${sysconfdir}/arinc-615a/arinc_615a_test_tha.json.template` and
  `/usr/bin/upload-complete-hook.sh`.
- Image = `arinc-dataload-image` (`require core-image-minimal`): only
  `arinc-615a busybox-udhcpc busybox-mdev busybox-inittab` plus the
  placeholder (`virtio_net` is built into the `qemuarm64` kernel, `=y`). Built
  with `TCLIBC = "musl"` and `INIT_MANAGER = "mdev-busybox"` (no systemd).
- Runtime closure comes via shlibs, never hand-listed: `musl`, `libgcc1`,
  `libstdc++6`, `libboost-program-options1.90.0`, `libspdlog1.17`, `libfmt12`,
  `libxml++-5.0-1` → `libxml2`.

## 3. Sequence diagrams (Upload, Download)

During Upload the **target acts as TFTP client** (`ReadOperation`, RRQ) against the
**host's TFTP server**, while the host pushes the load-list with a WRQ to the
target's `:59` and receives the status file through its own `writeOperation`.

```mermaid
sequenceDiagram
    participant H as Host: arinc_615a_operation
    participant HS as Host: TFTP server
    participant T as Target: arinc_615a_test_tha
    participant TS as Target: TFTP server :59
    participant K as Target: upload-complete-hook.sh
    Note over H,T: FIND / Information (discovery)
    H->>T: FIND query, 1001/udp (unicast -a, see §4.5)
    T-->>H: find_information (thwId ABCDEF, pos 123/456)
    H->>T: Information operation (targets_hardware check)
    T-->>H: targets_hardware (THC:12345, SN:12345, PNs)
    Note over H,K: Upload + optional post-upload hook
    H->>TS: WRQ load-list → :59/udp
    TS-->>H: ACK (list received into staging)
    T->>HS: RRQ HELLO.LUH + hello.txt (target is TFTP client)
    HS-->>T: DATA blocks (host serves media-set files)
    T->>T: write ./UPLOAD/hello.txt (trunc, CWD /var/lib/arinc-615a)
    T->>HS: WRQ status file
    HS-->>T: ACK
    T-->>H: FinalStatus accepted/finished
    T->>K: fork + execv(hook, "ABCDEF_123", "./UPLOAD")
    K-->>T: sha256sum + cat + cp → INSTALLED/ABCDEF_123/ (exit 0)
    K->>K: same HOOK: lines → ./DOWNLOAD/hook.log
```

Operator Defined Download (host pulls the files the target offers from
`./DOWNLOAD`). The target again acts as TFTP client towards the host's server
for the list and the files; the host's answer file (which files it wants) goes
to the target's `:59`:

```mermaid
sequenceDiagram
    participant H as Host: arinc_615a_operation
    participant HS as Host: TFTP server (--server-port)
    participant T as Target: arinc_615a_test_tha
    participant TS as Target: TFTP server :59
    Note over H,TS: OpDownload --download-all
    H->>TS: RRQ initialization file → :59/udp
    TS-->>H: DATA (Operation Accepted)
    T->>HS: WRQ file list (hook.log, 474 B)
    HS-->>T: ACK
    H->>TS: WRQ answer file (requested names) → :59/udp
    TS-->>H: ACK
    T->>HS: WRQ hook.log (DATA blocks)
    HS-->>T: ACK
    T->>HS: WRQ status files (in progress, completed)
    T-->>H: FinalStatus Operation completed (0003)
```

Port summary: FIND `1001/udp`, the load-list WRQ and the download answer WRQ
to target `:59/udp` are **host→guest** (need SLIRP `hostfwd=udp`); file RRQs
and the download file WRQs are **guest→host**
(outbound through SLIRP, no forward needed). If TFTP stalls after a working
FIND, capture the full `ss -ulpn` port set on both ends — the server may use
ephemeral data ports beyond 59, which expands the forward list.

## 4. Activity: reproduce the demo

```mermaid
flowchart TD
    A["Build image + native tools\nkas build + bitbake arinc-615a-native"] --> B["Compile media set & init manager\ncompiler + Create + ImportMediaSet"]
    B --> C["Boot musl image in QEMU\nhostfwd udp 1001, 59"]
    C --> D["Target: cat placeholder\n→ PLACEHOLDER"]
    D --> E["Target: udhcpc + copy JSON + sed hook\nstart arinc_615a_test_tha"]
    E --> F["Host: Find → Information\n(one at a time)"]
    F --> G["Host: Upload\n--server-port=6969 --port-option"]
    G --> H["Target: check HOOK log + INSTALLED copy\n→ Hello World"]
    H --> I["sha256sum matches on host & target?"]
    I -- no --> F
    I -- yes --> D1["Host: OpDownload --download-all\n→ hook.log"]
    D1 --> D2["Downloaded files match target?"]
    D2 -- no --> D1
    D2 -- yes --> J["Done"]
```

### 4.1 Prerequisites

Run on a Linux host with `kas` 5.5+ and the Yocto host packages installed, or
inside the `ghcr.io/siemens/kas/kas:5.5` container / devcontainer:

```sh
devcontainer up --workspace-folder .
devcontainer exec --workspace-folder . bash
```

All builds are wrynose (6.0) only. Existing `cfs`/`fprime` scarthgap configs
are untouched; the layer declares `LAYERSERIES_COMPAT = "scarthgap wrynose"`.

### 4.2 Build the native host tools

```sh
kas shell kas/arinc-dataload-wrynose-qemuarm64.yml -c \
  "bitbake arinc-615a-native && bitbake arinc-615a-native qemu-helper-native -c addto_recipe_sysroot"

# host arch, not ARM; --help lists the demo commands
file build/tmp/sysroots-components/x86_64/arinc-615a-native/usr/bin/arinc_615a_operation

ARINC_SYSROOT="$PWD/build/tmp/work/x86_64-linux/arinc-615a-native/1.0+git/recipe-sysroot-native"
export LD_LIBRARY_PATH="$ARINC_SYSROOT/usr/lib:$ARINC_SYSROOT/lib"
B="$ARINC_SYSROOT/usr/bin"
"$B/arinc_615a_operation" --help
```

Expected output:

```text
build/tmp/sysroots-components/x86_64/arinc-615a-native/usr/bin/arinc_615a_operation: ELF 64-bit LSB pie executable, x86-64, version 1 (GNU/Linux), dynamically linked, interpreter .../ld-linux-x86-64.so.2, ..., stripped

ARINC 615A Operation - (44f816d9)
Usage of .../arinc_615a_operation
Command Options:
  -c [ --command ] command Command to execute
  -h [ --help ]            Help
Commands are:
 * AdhocUpload - ARINC 615A Adhoc Upload Operation
 * BatchUpload - ARINC 615A Batch Upload Operation
 * Create - Create ARINC 665 Media Set Manager
 * Find - ARINC 615A FIND Query
 * ImportMediaSet - Import ARINC 665 Media Set
 * ImportMediaSetXml - Import ARINC Media Set XML
 * Information - ARINC 615A Information Operation
 * ListBatches - List batches contained within all ARINC 665 Media Sets
 * ListLoads - List Loads contained within all ARINC 665 Media Sets
 * ListMediaSets - List ARINC 665 Media Sets
 * MedDownload - ARINC 615A Media Defined Download Operation
 * OpDownload - ARINC 615A Operator Defined Download Operation
 * RemoveMediaSet - Remove ARINC 665 Media Set
 * Targets - List ARINC 615A Targets
 * Upload - ARINC 615A Upload Operation
 * UploadLoads - ARINC 615A Upload Loads Operation
```

(Alternatively, if running directly from `L=$PWD/build/tmp/sysroots-components/x86_64`, set
`export LD_LIBRARY_PATH=$L/spdlog-native/usr/lib:$L/fmt-native/usr/lib:$L/boost-native/usr/lib:$L/libxml++-5.0-native/usr/lib:$L/glibmm-native/usr/lib:$L/glib-2.0-native/usr/lib:$L/libxml2-native/usr/lib:$L/libffi-native/usr/lib:$L/libpcre2-native/usr/lib:$L/libsigc++-2.0-native/usr/lib`.)

Provides: `arinc_615a_operation`, `arinc_615a_download_request_file` + 8
`arinc_665_*` tools. GUI targets self-skip without Qt6.

### 4.3 Compile the media set and register in Media Set Manager

```sh
mkdir -p /tmp/demo665/src /tmp/demo665/out /tmp/demo665/manager
printf 'Hello World\n' > /tmp/demo665/src/hello.txt
sha256sum /tmp/demo665/src/hello.txt
cat > /tmp/demo665/media-set.xml <<'EOF'
<?xml version="1.0" encoding="utf-8" ?>
<MediaSet xmlns="http://www.thomas-vogt.de/Arinc665MediaSet" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://www.thomas-vogt.de/Arinc665MediaSet Arinc665MediaSet.xsd" PartNumber="DEMO01">
  <Content>
    <File Name="hello.txt" SourcePath="hello.txt"/>
    <Load Name="HELLO.LUH" PartNumber="HELLO01" Description="Hello World demo load">
      <TargetHardware ThwId="ABCDEF"><Position Pos="123"/></TargetHardware>
      <DataFile FilePath="/hello.txt" PartNumber="HELLOF01"/>
    </Load>
  </Content>
</MediaSet>
EOF
# NOTE: DataFile REQUIRES PartNumber (first compiler error without it).
"$B/arinc_665_media_set_compiler" -f /tmp/demo665/media-set.xml \
  -s /tmp/demo665/src -d /tmp/demo665/out -n DEMO
find /tmp/demo665/out | sort

# inspect (flags are --directory / --file, not positional):
"$B/arinc_665_ls" --directory /tmp/demo665/out/DEMO
"$B/arinc_665_print_load" --file /tmp/demo665/out/DEMO/MEDIUM_001/HELLO.LUH

# initialize Media Set Manager (MediaSetManager.json) and import MEDIUM_001:
"$B/arinc_615a_operation" -c Create --media-set-manager-dir=/tmp/demo665/manager
"$B/arinc_615a_operation" -c ImportMediaSet \
  --media-set-manager-dir=/tmp/demo665/manager \
  --source-directory=/tmp/demo665/out/DEMO/MEDIUM_001
"$B/arinc_615a_operation" -c ListLoads --media-set-manager-dir=/tmp/demo665/manager
```

Expected output snippets:

```text
d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  /tmp/demo665/src/hello.txt
ARINC 665 Media Set Compiler - (b2ffa0a)
Created Media Set DEMO in
 * [001]: DEMO/MEDIUM_001
/tmp/demo665/out
/tmp/demo665/out/DEMO
/tmp/demo665/out/DEMO/MEDIUM_001
/tmp/demo665/out/DEMO/MEDIUM_001/FILES.LUM
/tmp/demo665/out/DEMO/MEDIUM_001/HELLO.LUH
/tmp/demo665/out/DEMO/MEDIUM_001/LOADS.LUM
/tmp/demo665/out/DEMO/MEDIUM_001/hello.txt

"/tmp/demo665/out/DEMO/MEDIUM_001/HELLO.LUH" - ARINC 665 LOAD UPLOAD HEADER file
  File size is: 128
  Part Number: HELLO01
  Target HW ID: ABCDEF
    Position: 123
  Data File Filename: hello.txt
  Data File PN: HELLOF01
  Data File Size: 12
  Data File CRC: 0x1D23
  Load CRC 0x59F15073

ARINC 615A Operation - (44f816d9)
Create ARINC 665 Media Set Manager
Media Set Manager directory: /tmp/demo665/manager
ARINC 615A Operation - (44f816d9)
Import ARINC 665 Media Set
ARINC 615A Operation - (44f816d9)
List ARINC 665 Loads
Loading: 1/1 DEMO01 001:001
Media Set P/N:        DEMO01
Load Header Filename: HELLO.LUH
Load P/N:             HELLO01
```

Upload then uses `--media-set-manager-dir=/tmp/demo665/manager --media-set-pn=DEMO01 -fHELLO.LUH`
(pointing at raw `/tmp/demo665/out` without `Create` + `ImportMediaSet` fails with
`Media Set configuration file does not exists: .../MediaSetManager.json`).

Activity view of the same pipeline (what to do when the compiler complains):

```mermaid
flowchart TD
    A["Write source file\n/tmp/demo665/src/hello.txt\n'Hello World' + newline (12 B)"] --> B["Write media-set.xml\n1 File, 1 Load HELLO.LUH PN HELLO01\nThwId ABCDEF pos 123\nDataFile /hello.txt PN HELLOF01"]
    B --> C["Run compiler\narinc_665_media_set_compiler\n-f xml -s src -d out -n DEMO"]
    C --> D{"Fails with\n'PartNumber attribute\nmissing or empty'?"}
    D -- yes --> E["Add PartNumber to DataFile\n(not to File — File takes none)"]
    E --> C
    D -- no --> F["Check output\nDEMO/MEDIUM_001/\nhello.txt, HELLO.LUH,\nLOADS.LUM, FILES.LUM"]
    F --> G["Inspect\narinc_665_ls --directory\narinc_665_print_load --file"]
    G --> H{"PNs, THW, size 12,\nCRC 0x1D23 all match?"}
    H -- no --> B
    H -- yes --> I["Init Media Set Manager\nCreate + ImportMediaSet → /tmp/demo665/manager"]
```

### 4.4 Build the target image

```sh
kas build kas/arinc-dataload-wrynose-qemuarm64.yml
```

Expected rootfs footprint (`TCLIBC = "musl"`, `target: arinc-dataload-image`):

- `musl` image (`kas/arinc-dataload-wrynose-qemuarm64.yml`): 19 packages, 502 files,
  `25.2 MiB` uncompressed ext4 (`26,432,512` B) / `5.5 MiB` `.ext4.zst` (`5,776,827` B)

Check the configuration before booting:

```sh
kas shell kas/arinc-dataload-wrynose-qemuarm64.yml -c \
  "bitbake -e arinc-dataload-image | grep -E '^(DISTRO_FEATURES|TCLIBC|INIT_MANAGER)='"
```

Expected output:

```text
DISTRO_FEATURES="ipv4 usrmerge usrmerge "
INIT_MANAGER="mdev-busybox"
TCLIBC="musl"
```

Target layout:

- Binaries: `/usr/bin/arinc_615a_test_tha`, `/usr/bin/arinc_615a_operation`, …
- Template: `/etc/arinc-615a/arinc_615a_test_tha.json.template` (copy to
  `/var/lib/arinc-615a/arinc_615a_test_tha.json` and edit ports there — never
  the shipped template)
- Working dir: `/var/lib/arinc-615a` (CWD for the THA — `./UPLOAD` resolves here)
- Placeholder: `/var/lib/arinc-615a/UPLOAD/hello.txt` (`PLACEHOLDER`)
- Hook: `/usr/bin/upload-complete-hook.sh` (inert unless the JSON sets
  `upload_complete_hook`)
- Download directory: `/var/lib/arinc-615a/DOWNLOAD/` (`./DOWNLOAD` in the
  JSON; must exist or the THA denies the Download). Ships empty; the hook
  adds `hook.log`.

Image contents (wrynose; a BusyBox applet is used instead of the full tool
where one exists):

| Package                                                             | Why it is there                                                                                                   |
| ------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| `arinc-615a`                                                        | demo payload: THA + CLIs + JSON template + hook script                                                            |
| `packagegroup-core-boot` / `base-files` / `base-passwd` / `netbase` | minimal boot base (passwd, hostname, hosts)                                                                       |
| `busybox` + `busybox-inittab` + `busybox-mdev` + `busybox-udhcpc`   | init + gettys + coldplug (`virtio-net-pci`) + DHCP; applets cover `cat`/`ip`/`ps`/`sed`/`sha256sum`/`tar`/`flock` |
| `musl` / `libgcc1` / `libstdc++6`                                   | C/C++23 runtime (`ld-musl-aarch64.so.1`)                                                                          |
| `libboost-program-options1.90.0`                                    | only compiled Boost lib actually linked (rest header-only)                                                        |
| `libspdlog1.17` + `libfmt12`                                        | logging lib                                                                                                       |
| `libxml++-5.0-1` + `libxml2`                                        | 665 media-set XML (`libxml++-5.0` does not link `glibmm` at runtime)                                              |
| `ttyrun` / `update-alternatives-opkg`                               | console getty runner + BusyBox applet symlinks                                                                    |

Packages removed from the `core-image-minimal` set (the final 19 are listed in
`arinc-dataload-image-qemuarm64.rootfs.manifest`):
`tar` (`MACHINE_ESSENTIAL_EXTRA_RDEPENDS:remove`, qemu testimage debug
archives N/A on target), `busybox-syslog` (`BAD_RECOMMENDATIONS`, nothing
starts syslogd), `run-postinsts` + `util-linux-flock` (`ROOTFS_BOOTSTRAP_INSTALL = ""`
in `arinc-dataload-image.bb`, since all postinsts run offline at `do_rootfs`),
`libacl1`/`libattr1` (`acl`/`xattr` omitted from `DISTRO_FEATURES`), and
`ldconfig` (`musl` has no `ld.so.cache`).

### 4.5 Run the demo (QEMU)

FIND defaults to broadcast (`255.255.255.255`), which SLIRP user-mode does
**not** forward to the guest. Always pass unicast `-a` (guest IP, typically
`10.0.2.x`, or `localhost` with the forwards below) — never rely on broadcast
under `runqemu`.

CLI quoting rule (upstream `collect_unrecognized` drops space-separated
values): glue short opts (`-a127.0.0.1`) or use `--opt=value`
(`--target-id=ABCDEF_123`). Bare `-a X` misparses.

Demo port rule (QEMU/SLIRP): the host TFTP _server_ cannot bind the
well-known `:59` (QEMU's own hostfwd holds it, plus non-root), so the demo
runs it on `--server-port 6969` **with `--port-option`**. Both recipes also
decouple the _target-bound_ requests (initial RRQ, load-list WRQ, download
answer WRQ) to the well-known `:59`: with `--server-port` set, upstream aims them at
`tftpServerPort` — i.e. at the host itself. Without `--port-option` the
target likewise talks to itself (`Unexpected file received` / `Wrong
filename` for its own `.LUS` in its log) and the host sees a DLP timeout.
TFTP data ports need no extra forwards — return traffic passes SLIRP.

Activity view of the live exchange (§3 shows the wire sequence; this shows
the operator decisions, including every known failure signature):

```mermaid
flowchart TD
    A["Boot QEMU\nrunqemu + hostfwd udp::1001, udp::59"] --> B{"eth0 with\nDHCP lease?"}
    B -- "no interface" --> B1["Check kernel-module-virtio-net\n+ busybox-mdev coldplug"]
    B1 --> A
    B -- "up, no lease" --> B2["Check udhcpc running\nps + inittab"]
    B2 --> A
    B -- yes --> C["cat UPLOAD/hello.txt\n→ PLACEHOLDER (before)"]
    C --> D["Start THA from /var/lib/arinc-615a\n(copy template JSON, never edit shipped one)"]
    D --> E["Host: Targets -l targets.json\n→ sees ABCDEF_123"]
    E --> F["Host: Find -a guest-ip (unicast!)"]
    F --> G{"FIND answers?"}
    G -- no --> G1["Check forward mapping,\nlocal_*_address, and that\nbroadcast was NOT used"]
    G1 --> F
    G -- yes --> H["Host: Information -a -i ABCDEF_123"]
    H --> I["Host: Upload -a -i -d --media-set-pn -f"]
    I --> J{"TFTP completes?"}
    J -- "stalls" --> J1["ss -ulpn both ends:\nwrong side forwarded?\neph. data ports beyond 59?"]
    J1 --> I
    J -- yes --> K["Target: cat hello.txt\n→ Hello World (after)"]
    K --> L["sha256sum both sides"]
    L --> L1["Host: OpDownload --download-all\n→ hook.log"]
    L1 --> L2{"Download completes?"}
    L2 -- "stalls at 1004" --> L3["Check --server-port --port-option\nand the answer WRQ → :59"]
    L3 --> L1
    L2 -- yes --> L4["Compare downloaded files\nwith the target copies"]
    L4 --> M["Done"]
```

```sh
# boot with UDP forwards for FIND (1001) and the target TFTP server (59).
# needs -cpu cortex-a57 on this host (no /dev/kvm → TCG); serial on tcp:4321
DEPLOY="$PWD/build/tmp/deploy/images/qemuarm64"
QEMU_SYSROOT="$PWD/build/tmp/work/x86_64-linux/qemu-helper-native/1.0/recipe-sysroot-native"
zstd -d -f -k "$DEPLOY/arinc-dataload-image-qemuarm64.rootfs.ext4.zst" -o /tmp/arinc-demo.ext4

LD_LIBRARY_PATH="$QEMU_SYSROOT/usr/lib:$QEMU_SYSROOT/lib" \
  "$QEMU_SYSROOT/usr/bin/qemu-system-aarch64" \
  -machine virt -cpu cortex-a57 -m 512 -smp 2 -display none \
  -serial tcp:127.0.0.1:4321,server,nowait \
  -kernel "$DEPLOY/Image-qemuarm64.bin" \
  -append "root=/dev/vda rw console=ttyAMA0 net.ifnames=0 swiotlb=0" \
  -drive id=disk0,file=/tmp/arinc-demo.ext4,if=none,format=raw \
  -device virtio-blk-pci,drive=disk0 \
  -netdev user,id=net0,hostfwd=udp::1001-:1001,hostfwd=udp::59-:59 \
  -device virtio-net-pci,netdev=net0 &
```

On the QEMU target console (`nc 127.0.0.1 4321`, login `root`, empty password):

```sh
uname -a
ls -l /lib/ld-musl-aarch64.so.1
cat /var/lib/arinc-615a/UPLOAD/hello.txt

ip link set eth0 up
udhcpc -i eth0 -n -q -t 5 -T 2
ip a show eth0

cd /var/lib/arinc-615a
cp -f /etc/arinc-615a/arinc_615a_test_tha.json.template ./arinc_615a_test_tha.json
sed -i '/"upload_operation": {/a\        "upload_complete_hook": "/usr/bin/upload-complete-hook.sh",' \
  arinc_615a_test_tha.json
grep -n -C2 'upload_complete_hook' arinc_615a_test_tha.json
arinc_615a_test_tha > tha-debug.log 2>&1 &
```

Expected target bringup output:

```text
Space Grade Linux 0.1 qemuarm64 /dev/ttyAMA0
qemuarm64 login: root

Linux qemuarm64 6.18.39-yocto-standard #1 SMP PREEMPT ... aarch64 GNU/Linux
lrwxrwxrwx    1 root     root             7 ... /lib/ld-musl-aarch64.so.1 -> libc.so
PLACEHOLDER - this file is overwritten by the ARINC 615A Upload demo.
If you can read this after the demo, the data load did not happen.

udhcpc: started, v1.37.0
udhcpc: broadcasting discover
udhcpc: broadcasting select for 10.0.2.15, server 10.0.2.2
udhcpc: lease of 10.0.2.15 obtained from 10.0.2.2, lease time 86400
/etc/udhcpc.d/50default: Adding DNS 10.0.2.3
2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc pfifo_fast state UP qlen 1000
    link/ether 52:54:00:12:34:56 brd ff:ff:ff:ff:ff:ff
    inet 10.0.2.15/24 brd 10.0.2.255 scope global eth0

62-      },
63-      "upload_operation": {
64:        "upload_complete_hook": "/usr/bin/upload-complete-hook.sh",
65-        "enabled": true,
66-        "directory": ".\/UPLOAD",
```

On the host, escalate one command at a time (`Find` → `Information` → `Upload`):

```sh
# NOTE: the FIND binary aborts (SIGABRT, exit 134) AFTER printing results —
# always redirect to a file and grep it; piped stdout is lost on abort.
"$B/arinc_615a_operation" -c Find -a127.0.0.1 --find-port=1001 -p \
  > /tmp/find.out 2>/tmp/find.err; true
cat /tmp/find.out

"$B/arinc_615a_operation" --log-level=warn -c Information \
  -a127.0.0.1 --target-id=ABCDEF_123 --server-port=6969 --port-option

"$B/arinc_615a_operation" --log-level=warn -c Upload \
  -a127.0.0.1 --target-id=ABCDEF_123 \
  --media-set-manager-dir=/tmp/demo665/manager --media-set-pn=DEMO01 \
  -fHELLO.LUH --server-port=6969 --port-option
```

Expected host `Find`, `Information`, and `Upload` outputs:

```text
ARINC 615A Operation - (44f816d9)
ARINC 615A FIND Query
Response from 127.0.0.1:
  THW ID:            'ABCDEF'
  THW Type Name:     'TEST THA'
  THW Position:      '123'
  Literal Name:      'TEST THA App'
  Manufacturer Code: 'Thomas Vogt'
  ** Target ID **    'ABCDEF_123'
Response from 127.0.0.1:
  THW ID:            'ABCDEF'
  THW Type Name:     'TEST THA'
  THW Position:      '456'
  Literal Name:      'TEST THA App'
  Manufacturer Code: 'Thomas Vogt'
  ** Target ID **    'ABCDEF_456'
ARINC 615A FIND Query finished

ARINC 615A Operation - (44f816d9)
ARINC 615A Information Operation
Initialisation Response:
  Initialisation Code: Operation Accepted (0001)
  Status Description:  ''
Information Integrity: Valid
Target Hardware Information:
  Literal Name:  'THC:12345'
  Serial Number: 'SN:12345'
  Part Number Information:
    Part Number:      'PNp1:12345'
    Amendment:        ''
    Part Designation: 'PDTp1:12345'
  Part Number Information:
    Part Number:      'PNp2:12345'
    Amendment:        'AMp2:12345'
    Part Designation: 'PDTp2:12345'
Operation finished:
  Final Status Code:        Operation completed (0003)
  Final Status Description: ''

ARINC 615A Operation - (44f816d9)
ARINC 615A Upload Operation
Loading: 1/1 DEMO01 001:001
Initialisation Response:
  Initialisation Code: Operation Accepted (0001)
  Status Description:  ''
Upload Status:
  Counter:            0
  Status Code:        Operation Accepted (0001)
  Status Description: ''
  Ratio:              0%
  Exception Timer:    0
  Estimated Time:     0
Upload Status:
  Counter:            1
  Status Code:        Operation in progress (0002)
  Status Description: ''
  Ratio:              0%
  Exception Timer:    0
  Estimated Time:     -1
  Load Info:
    Header Filename:    'HELLO.LUH'
    Part Number:        'HELLO01'
    Ratio:              0%
    Status Code:        Operation Accepted (0001)
    Status Description: ''
Upload Status:
  Counter:            2
  Status Code:        Operation completed (0003)
  Status Description: ''
  Ratio:              0%
  Exception Timer:    0
  Estimated Time:     0
  Load Info:
    Header Filename:    'HELLO.LUH'
    Part Number:        'HELLO01'
    Ratio:              100%
    Status Code:        Operation completed (0003)
    Status Description: ''
Operation finished:
  Final Status Code:        Operation completed (0003)
  Final Status Description: ''
```

Check the received payload, `INSTALLED/` copy, `sha256sum` match, and
`tha-debug.log` on the target:

```sh
cat /var/lib/arinc-615a/UPLOAD/hello.txt
cat /var/lib/arinc-615a/INSTALLED/ABCDEF_123/hello.txt
sha256sum /var/lib/arinc-615a/UPLOAD/hello.txt \
          /var/lib/arinc-615a/INSTALLED/ABCDEF_123/hello.txt
cat /var/lib/arinc-615a/tha-debug.log
```

Expected target output:

```text
Hello World
Hello World
d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  /var/lib/arinc-615a/UPLOAD/hello.txt
d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  /var/lib/arinc-615a/INSTALLED/ABCDEF_123/hello.txt
ARINC 615A THA
HOOK: upload-complete target=ABCDEF_123 dir=./UPLOAD
HOOK: listing ./UPLOAD:
HOOK: ls: -rw-r--r--    1 root     root            12 Dec 16 00:18 hello.txt
HOOK: sha256: d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  ./UPLOAD/hello.txt
HOOK: hello.txt content:
HOOK: hello.txt: Hello World
HOOK: installed copy to ./INSTALLED/ABCDEF_123/
HOOK: installed: -rw-r--r--    1 root     root            12 Dec 16 00:18 hello.txt
HOOK: done at 2026-12-16T00:18:41Z
```

Download the files the target offers. The THA lists the regular files under
`./DOWNLOAD` when the operation starts, by file name. The only file there is
`hook.log`, written by the hook during the Upload:

```sh
"$B/arinc_615a_operation" --log-level=warn -c OpDownload \
  -a127.0.0.1 --target-id=ABCDEF_123 --download-all \
  --download-base-directory=/tmp/demo665/download \
  --server-port=6969 --port-option
find /tmp/demo665/download | sort
cat /tmp/demo665/download/DNLD_DATA_*/hook.log
sha256sum /tmp/demo665/download/DNLD_DATA_*/hook.log
```

Expected host `OpDownload` output and `find`:

```text
ARINC 615A Operation - (44f816d9)
ARINC 615A Operator Defined Download Operation
Initialisation Response:
	Initialisation Code: Operation Accepted (0001)
	Status Description:  ''
Download Status:
	Counter:            0
	Status Code:        Operation Accepted (0001)
	Status Description: ''
	Ratio:              0%
	Exception Timer:    0
	Estimated Time:     0
Received File List:
	Filename:    hook.log
	Description: Size: 474
Download Status:
	Counter:            1
	Status Code:        Operation in progress (0002)
	Status Description: ''
	Ratio:              0%
	Exception Timer:    0
	Estimated Time:     -1
	File Info:
		Filename:           'hook.log'
		Status Code:        Operation in progress (0002)
		Status Description: ''
Download Status:
	Counter:            2
	Status Code:        Operation completed (0003)
	Status Description: ''
	Ratio:              0%
	Exception Timer:    0
	Estimated Time:     0
	File Info:
		Filename:           'hook.log'
		Status Code:        Operation completed (0003)
		Status Description: ''
Operation finished:
	Final Status Code:        Operation completed (0003)
	Final Status Description: ''
TFTP RX:
WriteRequest          : Count: 5 Total Size: 260
Data                  : Count: 6 Total Size: 622
Acknowledgement       : Count: 2 Total Size: 8
OptionsAcknowledgement: Count: 1 Total Size: 13
Total                 : Count: 14 Total Size: 903

TFTP TX:
ReadRequest           : Count: 1 Total Size: 34
WriteRequest          : Count: 1 Total Size: 23
Data                  : Count: 1 Total Size: 22
Acknowledgement       : Count: 12 Total Size: 48
Total                 : Count: 15 Total Size: 127
/tmp/demo665/download
/tmp/demo665/download/DNLD_DATA_ABCDEF_123_20261216_031221UTC
/tmp/demo665/download/DNLD_DATA_ABCDEF_123_20261216_031221UTC/hook.log
/tmp/demo665/download/DNLD_INFO_ABCDEF_123_20261216_031221UTC.txt
```

Expected downloaded `hook.log`, and the same `sha256sum` on the target
(`sha256sum DOWNLOAD/hook.log` in `/var/lib/arinc-615a`):

```text
HOOK: upload-complete target=ABCDEF_123 dir=./UPLOAD
HOOK: listing ./UPLOAD:
HOOK: ls: -rw-r--r--    1 root     root            12 Dec 16 03:12 hello.txt
HOOK: sha256: d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  ./UPLOAD/hello.txt
HOOK: hello.txt content:
HOOK: hello.txt: Hello World
HOOK: installed copy to ./INSTALLED/ABCDEF_123/
HOOK: installed: -rw-r--r--    1 root     root            12 Dec 16 03:12 hello.txt
HOOK: done at 2026-12-16T03:12:20Z
00647667ae31963f1c8312d535c3e79e849b9ec9bdf0722cef3cabf5373d4431  .../DNLD_DATA_ABCDEF_123_20261216_031221UTC/hook.log
```

Failure signatures:

- no `eth0` → `busybox-mdev` coldplug not running
- interface up, no lease → `udhcpc` not started (check inittab/init scripts)
- FIND no answer → forwarding mapping or `local_*_address` wrong, or
  broadcast was used instead of unicast `-a`
- FIND ok but TFTP stalls → wrong side's port forwarded, or the server uses
  ephemeral data ports — record the full `ss -ulpn` set on both ends, not
  just 59
- Upload stalls at `Load list file could not be transmitted` (1004) with the
  host WRQ-ing itself → native recipe lacks the `:59` decouple
  (initial RRQ + load-list WRQ both used `--server-port`); rebuild
  `arinc-615a-native`
- Download stalls with `Download answer file could not be transmitted` (1004)
  → native recipe lacks the `:59` decouple for the download answer file (§5);
  rebuild `arinc-615a-native`
- Download denied with `Download Directory does not exist` → no
  `/var/lib/arinc-615a/DOWNLOAD` on the target, or the THA was not started
  from `/var/lib/arinc-615a`
- Upload DLP-timeout + target log `Unexpected file received` / `Wrong
filename` → `--port-option` was omitted: the target status WRQs go to
  itself instead of the host server
- FIND prints targets then aborts (`FindClientException`, exit 134) → cosmetic;
  redirect to a file and grep, do not pipe
- THA startup `Find Server ... Address already in use` → cosmetic (two FIND
  servers share port 1001); FIND still answers
- `Targets` errors `--targets-list is required but missing` → pass `-l` file
  (the option is mandatory)

Expected result: from a cold boot, the commands above land the payload on the
target. The host reports `Operation completed (0003)`, `tha-debug.log` carries
the `HOOK:` lines, and the `Hello World` `sha256` is identical for the host
source, `UPLOAD/`, and `INSTALLED/ABCDEF_123/`. `OpDownload` then reports
`Operation completed (0003)` and the downloaded `hook.log` has the same
`sha256` as `DOWNLOAD/hook.log` on the target.

## 5. Dependencies (wrynose 6.0.3) and wrynose-only patches

| Build dep    | Version                    | OE recipe    | Notes                                                                                                                                                  |
| ------------ | -------------------------- | ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| CMake        | 4.3.1 (upstreams asks 4.4) | cmake        | `do_configure:prepend` sed `4.4`→`3.28` (151 files) + `FILE_SET SOURCES`→plain `PRIVATE` (4.3 lacks `SOURCES`)                                         |
| GCC          | host 14.2 / target 15.3    | gcc          | host needed `std::from_range`→loop/lambda patches (`TargetInformation.cpp`, `Arinc649TestData.cpp`); target 15.3 needs no patch                        |
| Boost        | 1.90.0                     | boost        | drop `boost/asio/fwd.hpp` includes (removed in 1.90)                                                                                                   |
| spdlog       | 1.17.0                     | spdlog       | native variant from upstream                                                                                                                           |
| Catch2       | 3.14.0                     | catch2       | v3 API, unconditional `REQUIRED`                                                                                                                       |
| libxml++-5.0 | 5.4.0                      | libxml++-5.0 | native via `recipes-support/libxml/libxml++-5.0_%.bbappend` + `glibmm_2.66.8` via `recipes-support/glib-2.0/glibmm_%.bbappend` (+ meson pkgconfig fix) |
| Qt6          | —                          | —            | not needed (GUI self-skips)                                                                                                                            |

Runtime closure is via shlibs: `musl`, `libgcc1`, `libstdc++6`,
`libboost-program-options1.90.0`, `libspdlog1.17`, `libfmt12`, and
`libxml++-5.0-1` → `libxml2`.

Demo/QEMU functional patches (shared in `arinc-615a.inc` + `arinc-615a_1.0.bb`,
`bbfatal`-guarded against upstream drift):

| #   | File                                                                             | Change                                                               | Why                                                                      |
| --- | -------------------------------------------------------------------------------- | -------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| 1   | `app/arinc_615a_test_tha/arinc_615a_test_tha.cpp`                                | `is_directory` → `!is_directory` (Upload guard)                      | upstream bug: pre-created `./UPLOAD` made every Upload `OperationDenied` |
| 2   | `host/.../OperationImpl.cpp`                                                     | initial RRQ → `Arinc615a::DefaultArinc615aTftpPort` (`:59`)          | `--server-port` moved the RRQ target to the host itself                  |
| 3   | `host/.../UploadOperationImpl.cpp`                                               | load-list WRQ → `:59`                                                | same single-`tftpServerPort` bug: load list WRQ'd at host (1004)         |
| 4   | `app/arinc_615a_test_tha/arinc_615a_test_tha.cpp`                                | `setvbuf(stdout, _IONBF)`                                            | stdout to file is block-buffered; makes `tha-debug.log` live             |
| 5   | `app/arinc_615a_test_tha/{UploadOperationConfiguration,TargetUploadOperation}.*` | `upload_complete_hook` invoked via `fork()`/`execv()` on `Completed` | demo checksum+install without shell injection; default OFF               |
| 6   | `host/.../OperatorDefinedDownloadOperationImpl.cpp`                              | download answer WRQ → `:59`                                          | same single-`tftpServerPort` bug: answer file WRQ'd at host (1004)       |

## 6. Post-upload hook (demo-only)

After a Completed Upload the target runs a configurable action with the
media set (checksum + install), instead of ending at "files dropped in
`./UPLOAD`". Stock upstream only stores files — no flashing, no
activation.

Upstream behavior: the target writes via `StreamFile` into `opConfig.directory`;
the target stack has no `mtd`/flash/erase code, and
checksum validation is deferred upstream (`(void)file` —
"will be used in feature").

Recipe patch (target `arinc-615a_1.0.bb`, grep-gated):
`upload_complete_hook` in `UploadOperationConfiguration`
(from/toProperties) + stored target ID + `finished()` invokes
`<hook> <target-id> <upload-dir>` directly via `fork()`/`execv()`/`waitpid()`
(no shell interpolation of network-supplied `targetId`) on Completed only, exit
code logged, non-zero cannot fail the completed op.

Shipped script `upload-complete-hook.sh` (`/usr/bin`, BusyBox applets
only: `ls`, `sha256sum`, `cat`, `mkdir`, `cp`): lists + `sha256sum`s each
received file, `cat`s `hello.txt`,
install-copies to `INSTALLED/<target-id>/` (sibling of `UPLOAD`, e.g.
`/var/lib/arinc-615a/INSTALLED/ABCDEF_123/` — the copy/install step a
real target would use). Always exits 0. All output prefixed `HOOK:` for
`tha-debug.log` grepping. The same lines are written to `DOWNLOAD/hook.log`
(truncated on every run; skipped when `DOWNLOAD/` does not exist), so the host
can fetch them with `OpDownload` (§4.5).

Default OFF: absent `upload_complete_hook` key = upstream behaviour.
Demo bringup registers it using BusyBox `sed` (no Python required on target;
matches `"upload_operation": {` because the upstream template escapes the
upload path as `".\/UPLOAD"`):

```sh
# on target, after copying the template (never edit the shipped one):
cd /var/lib/arinc-615a
cp -f /etc/arinc-615a/arinc_615a_test_tha.json.template ./arinc_615a_test_tha.json
sed -i '/"upload_operation": {/a\        "upload_complete_hook": "/usr/bin/upload-complete-hook.sh",' \
  arinc_615a_test_tha.json
grep -n -C2 'upload_complete_hook' arinc_615a_test_tha.json
arinc_615a_test_tha > tha-debug.log 2>&1 &
```

Expected after Upload `Operation completed (0003)`:

```sh
grep HOOK tha-debug.log
ls -l /var/lib/arinc-615a/INSTALLED/ABCDEF_123/
sha256sum /var/lib/arinc-615a/INSTALLED/ABCDEF_123/hello.txt
```

Expected output:

```text
HOOK: upload-complete target=ABCDEF_123 dir=./UPLOAD
HOOK: listing ./UPLOAD:
HOOK: ls: -rw-r--r--    1 root     root            12 Dec 16 00:18 hello.txt
HOOK: sha256: d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  ./UPLOAD/hello.txt
HOOK: hello.txt content:
HOOK: hello.txt: Hello World
HOOK: installed copy to ./INSTALLED/ABCDEF_123/
HOOK: installed: -rw-r--r--    1 root     root            12 Dec 16 00:18 hello.txt
HOOK: done at 2026-12-16T00:18:41Z
-rw-r--r--    1 root     root            12 Dec 16 00:18 hello.txt
d2a84f4b8b650937ec8f73cd8be2c74add5a911ba64df27458ed8229da804a26  /var/lib/arinc-615a/INSTALLED/ABCDEF_123/hello.txt
```

Extension path (real target, not demo): replace the script body with real
checks — CRC16 from the `.LUH` per ARINC 665, signatures — and real
install — atomic rename, service restart, rollback. Failure signatures:
hook lines absent → JSON key path wrong (hook never ran, op still
Completed — by design); `HOOK: upload dir missing` → CWD not
`/var/lib/arinc-615a` when THA was started; copy fails → `INSTALLED/`
parent not writable (non-fatal, op still Completed).

Sequence (hook step, appended to §3 Upload):

```mermaid
sequenceDiagram
    participant T as Target: arinc_615a_test_tha
    participant H as Hook: upload-complete-hook.sh
    Note over T: Upload ... Operation completed (0003)
    T->>H: <hook> <target-id> <upload-dir> (blocking, Completed only)
    H-->>T: exit 0 (logged, never fails op)
    Note over H: list + sha256sum + cat hello.txt + copy to INSTALLED/<id>/<br/>HOOK: lines also appended to DOWNLOAD/hook.log
```

## 7. Links

- Tracking issue: <https://github.com/elisa-tech/wg-aerospace/issues/285>
- Upstream: <https://git.thomas-vogt.de/avionics/arinc-615a> and siblings
- SGL PRs #77/#79 (slim distro features): `kristoffermodig/meta-sgl#sgl-distro-slim`, `balister/meta-sgl#distro-features`
