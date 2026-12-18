# SPDX-License-Identifier: MIT
SUMMARY = "ARINC 615A data-load demo target image (minimal SGL)"
DESCRIPTION = "Minimal SGL image for the ARINC 615A/665 QEMU demo on qemuarm64. \
Requires core-image-minimal and appends only the demo's runtime closure: \
arinc-615a (target THA + CLIs), BusyBox network/tooling (udhcpc for DHCP, mdev \
for coldplug, inittab gettys), the placeholder \
hello.txt at /var/lib/arinc-615a/UPLOAD/hello.txt, and the empty DOWNLOAD \
directory the upload hook writes hook.log into. Systemd is not installed \
(INIT_MANAGER = \"mdev-busybox\" in the kas config). \
See docs/README.arinc-dataload.md."

LICENSE = "MIT"

require recipes-core/images/core-image-minimal.bb

# image.bbclass hard-assigns ROOTFS_BOOTSTRAP_INSTALL = "run-postinsts" after
# local.conf is parsed. run-postinsts RDEPENDS on util-linux-flock, and
# oe/rootfs.py removes run-postinsts without --autoremove once offline postinsts
# finish, leaving util-linux-flock orphaned in the rootfs. All postinsts run
# offline at do_rootfs and BusyBox inittab has no SysV rcS.d runner anyway.
ROOTFS_BOOTSTRAP_INSTALL = ""

IMAGE_INSTALL:append = " arinc-615a busybox-udhcpc busybox-mdev busybox-inittab"
# NOTE: no kernel-module-virtio-net — virtio_net is built into the qemuarm64
# kernel (=y), so no such module package exists. If eth0 ever fails to
# appear, suspect mdev coldplug, not the kernel driver.

# Placeholder payload for the before/after demo.
# Content must NOT be "Hello World" — the demo overwrites it and the new
# content shows the transfer. Keep it short and grep-friendly.
# Generated inline below: the exact bytes are documented in
# docs/README.arinc-dataload.md §4.5 (canonical source — edit there first,
# mirror here). No files/ payload, no SRC_URI/file:// (image recipes run
# do_fetch as noexec, so a file:// entry would never be unpacked).

# The THA's Upload handler writes to a path relative to its CWD (./UPLOAD in
# the JSON). This image fixes the convention to /var/lib/arinc-615a so
# that relative ./UPLOAD resolves to /var/lib/arinc-615a/UPLOAD.
# For image recipes the rootfs is ${IMAGE_ROOTFS}, not ${D} — use
# ROOTFS_POSTPROCESS_COMMAND so the file lands in the final rootfs, not in the
# recipe's ${D} (which is not deployed for images).
ROOTFS_POSTPROCESS_COMMAND:append = " arinc_dataload_install_hello;"

arinc_dataload_install_hello() {
    install -d ${IMAGE_ROOTFS}/var/lib/arinc-615a/UPLOAD
    printf '%s\n' \
        'PLACEHOLDER - this file is overwritten by the ARINC 615A Upload demo.' \
        'If you can read this after the demo, the data load did not happen.' \
        > "${IMAGE_ROOTFS}/var/lib/arinc-615a/UPLOAD/hello.txt"
    chmod 0644 "${IMAGE_ROOTFS}/var/lib/arinc-615a/UPLOAD/hello.txt"

    # Files in DOWNLOAD/ (relative to the THA CWD, like ./UPLOAD) are the ones the
    # THA offers to an Operator Defined Download, keyed by file name. It must
    # exist or the THA denies the operation. upload-complete-hook.sh adds
    # hook.log here at run time.
    install -d ${IMAGE_ROOTFS}/var/lib/arinc-615a/DOWNLOAD
}

# Keep the image free of debug/network extras beyond udhcpc/mdev/inittab
# (the kas fragment already strips ssh-server-openssh, package-management,
# debug-tweaks via IMAGE_FEATURES:remove). BusyBox applets cover cat/ip/ps
# — add iproute2 only if the ip applet is disabled (check busybox --list).
# SPDX remains on unless the size budget forces INHERIT_DISTRO:remove = "create-spdx".
