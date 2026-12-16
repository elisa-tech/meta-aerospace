# SPDX-License-Identifier: MIT
SUMMARY = "ARINC 615A/665 data loader tool suite (host tools)"
DESCRIPTION = "Host-side command line tools from Thomas Vogt's ARINC 615A/665 \
tool suite: the ARINC 615A data loader operation CLI (arinc_615a_operation) and \
the ARINC 665 media set tools (media_set_manager, compiler, decompiler, check, \
ls, print_*). Built from all seven upstream repositories, which are written to \
be composed via CMake FetchContent, so a single recipe bundles every source \
(see docs/README.arinc-dataload.md)."

require arinc-615a.inc

inherit cmake native pkgconfig

# Native variants on wrynose:
#   boost-native (BBCLASSEXTEND in boost.inc), catch2-native 3.14.0, spdlog-native,
#   pkgconf-native (the pkgconfig recipe was renamed pkgconf in oe-core) — all from
#   existing recipes. libxml++-5.0 and glibmm-2.68 have no native variant upstream,
#   so this layer adds BBCLASSEXTEND via .bbappend (smallest diff):
#   recipes-support/libxml/libxml++-5.0_%.bbappend,
#   recipes-support/glib-2.0/glibmm_%.bbappend (note: libxml++-5.0 pairs with the
#   glibmm-2.4 API line, recipe glibmm_2.66.8 — not glibmm-2.68).
# inherit pkgconfig sets up PKG_CONFIG_PATH into the native sysroot (665's lib does
# find_package(PkgConfig REQUIRED) for Libxmlpp); the explicit pkgconf-native keeps
# the binary present even if the class wiring ever changes.
DEPENDS = "boost-native catch2-native libxml++-5.0-native pkgconf-native spdlog-native"

do_configure:prepend() {
    arinc_615a_patch_common
}

# Native CLI surface: loader CLI + media-set tools. Target names come from
# app/*/CMakeLists.txt in the pinned checkouts. The GUI apps
# (arinc_615a_data_loader_gui, arinc_665_*_gui) self-skip without Qt6 and
# the *_unit_test apps are not shipped. Binaries are located with find because
# FetchContent builds subprojects under ${B}/_deps/<name>-build, so the paths
# are not stable enough to hardcode; a renamed target fails loudly via bbfatal.
ARINC_615A_NATIVE_BINS = "arinc_615a_operation arinc_615a_download_request_file"
ARINC_665_NATIVE_BINS = "arinc_665_ls arinc_665_print_xml arinc_665_print_load arinc_665_print_media_set arinc_665_media_set_compiler arinc_665_media_set_check arinc_665_media_set_decompiler arinc_665_media_set_manager"

do_install() {
    install -d ${D}${bindir}
    for prog in ${ARINC_615A_NATIVE_BINS} ${ARINC_665_NATIVE_BINS}; do
        bin="$(find ${B} -name "${prog}" -type f -executable | head -n 1)"
        if [ -z "${bin}" ]; then
            bbfatal "${prog} was not built; check that its app subdirectory was configured"
        fi
        install -m 0755 "${bin}" ${D}${bindir}/
    done
}
