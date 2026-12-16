# SPDX-License-Identifier: MIT
# Native variant required by arinc-615a-native via libxml++-5.0-native
# (meta-oe's libxml++-5.0 pairs with the glibmm-2.4 API line, i.e. recipe
# glibmm_2.66.8 — not glibmm-2.68). Upstream recipe has no BBCLASSEXTEND;
# adding it here is the smallest diff. Its native chain
# is complete: mm-common-native, glib-2.0-native (glib.inc) and
# libsigc++-2.0-native all exist.
BBCLASSEXTEND = "native"

# Wrynose 6.0.3 + trixie host (kas 5.5, meson 1.10.2): glibmm-native's meson
# cross file lacks a pkg-config binary for the host, so `meson setup` fails
# with "Pkg-config binary missing" / "Automatic wrap-based downloading is
# disabled" for sigc++-2.0. The native pkg-config is at
# recipe-sysroot-native/usr/bin/pkg-config, but meson doesn't find it via
# the cross file's [binaries]. Inject it for the native build.
do_configure:prepend:class-native() {
    # meson cross file is at ${WORKDIR}/meson.cross or ${B}/meson-private
    # For glibmm-native, the cross file is meson-glibmm-native.cross in ${WORKDIR}
    if [ -f "${WORKDIR}/meson.cross" ]; then
        grep -q "^\s*pkgconfig" "${WORKDIR}/meson.cross" || echo "pkgconfig = 'pkg-config'" >> "${WORKDIR}/meson.cross"
    fi
    # Also handle the per-recipe cross file
    for f in "${WORKDIR}"/meson*.cross "${B}"/meson-private/cross*.ini; do
        [ -f "$f" ] || continue
        grep -q "pkgconfig" "$f" || echo "pkgconfig = 'pkg-config'" >> "$f"
    done
}
