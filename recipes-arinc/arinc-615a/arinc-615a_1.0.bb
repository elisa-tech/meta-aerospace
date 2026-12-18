# SPDX-License-Identifier: MIT
SUMMARY = "ARINC 615A/665 target data loader (THA) and CLI tools"
DESCRIPTION = "Target-side package from Thomas Vogt's ARINC 615A/665 tool suite: \
the example target hardware application (arinc_615a_test_tha) plus the \
ARINC 615A operation CLI and ARINC 665 media-set tools for on-target \
inspection. Shares the same seven-repository FetchContent bundle as \
arinc-615a-native (see docs/README.arinc-dataload.md). \
The THA is configured via JSON (installed at ${sysconfdir}/arinc-615a/); \
its Upload handler writes to a path relative to its working directory, \
so the image recipe fixes the CWD to /var/lib/arinc-615a and ships the \
placeholder at /var/lib/arinc-615a/UPLOAD/hello.txt."

require arinc-615a.inc

# Demo hook (target only): post-upload checksum + install script.
# Shipped but inert unless the JSON enables it (upload_complete_hook key).
FILESEXTRAPATHS:prepend := "${THISDIR}/files:"
SRC_URI += "file://upload-complete-hook.sh"

inherit cmake pkgconfig

# Runtime closure is pulled via shlib deps — do not list libstdc++ etc. by hand.
# Build deps mirror the native recipe but as target variants (no -native suffix).
# boost provides headers+program_options, libxml++-5.0 brings glibmm/libxml2, spdlog
# is the logging lib, pkgconf for the PkgConfig find, catch2 for the unconditional
# Catch2::Catch2 link in lib/*/CMakeLists.txt (no BUILD_TESTING guard).
DEPENDS = "boost catch2 libxml++-5.0 pkgconf spdlog"

# DEBUG_PREFIX_MAP only remaps S (= arinc_615a), B and the sysroots, but the
# seven FetchContent checkouts live in sibling UNPACKDIR dirs. Without remaps
# for the six siblings, DWARF in -dbg references TMPDIR and do_package_qa
# fails with [buildpaths]. Map them to the same /usr/src/debug path.
DEBUG_PREFIX_MAP:append = " \
    -ffile-prefix-map=${UNPACKDIR}/arinc_665=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
    -ffile-prefix-map=${UNPACKDIR}/arinc_649=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
    -ffile-prefix-map=${UNPACKDIR}/helper=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
    -ffile-prefix-map=${UNPACKDIR}/tftp=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
    -ffile-prefix-map=${UNPACKDIR}/commands=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
    -ffile-prefix-map=${UNPACKDIR}/qt_icon_resources=/usr/src/debug/${PN}/${EXTENDPE}${PV}-${PR} \
"

do_configure:prepend() {
    arinc_615a_patch_common

    # Debug aid for the QEMU demo (keep): unbuffer stdout in the test THA so
    # `tha-debug.log` shows live progress even though stdout is redirected to
    # a file (block-buffered by default). stderr was already unbuffered.
    tha_main="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/arinc_615a_test_tha.cpp"
    if [ -f "$tha_main" ] && ! grep -q "setvbuf( stdout" "$tha_main"; then
        python3 - "$tha_main" << 'PYEOF6'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
inc = "#include <cstdlib>"
anchor = "int main( const int argc, char * argv[] )\ntry\n{\n  spdlog::set_level"
assert inc in t and anchor in t, f"Anchor missing in {p}"
t = t.replace(inc, "#include <cstdio>\n" + inc, 1)
t = t.replace(anchor, "int main( const int argc, char * argv[] )\ntry\n{\n  std::setvbuf( stdout, nullptr, _IONBF, 0 );\n  spdlog::set_level", 1)
p.write_text(t)
PYEOF6
    fi
    # Demo hook (grep-gated, demo-only): run a configurable action
    # after a Completed Upload (checksum + install), instead of ending at
    # "files dropped in ./UPLOAD". Upstream stock only stores files.
    # - UploadOperationConfiguration gains `upload_complete_hook` (from/toProperties).
    # - TargetUploadOperation stores the targetId and invokes
    #   `<hook> <target-id> <upload-dir>` directly via fork/execv/waitpid (no
    #   shell interpolation of network-supplied targetId) on Completed only,
    #   after logging Operation finished and before releasing the op slot.
    # - Default OFF: absent key = empty hook = upstream behaviour.
    uoc_hpp="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/UploadOperationConfiguration.hpp"
    if [ -f "$uoc_hpp" ] && ! grep -q "uploadCompleteHook" "$uoc_hpp"; then
        python3 - "$uoc_hpp" << 'PYEOF_HOOK_H'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
anchor = "//! Checksum Option enabled (only ARINC 615A-3+)\n  bool checksumOption{ false };"
assert anchor in t and "#include <filesystem>" in t, f"Anchor missing in {p}"
t = t.replace(
    anchor,
    anchor + "\n  //! Post-upload hook (demo only): `<hook> <target-id> <upload-dir>`, empty = disabled.\n  std::string uploadCompleteHook{};",
    1,
)
t = t.replace(
    "#include <filesystem>",
    "#include <filesystem>\n\n#include <string>",
    1,
)
p.write_text(t)
PYEOF_HOOK_H
    fi
    uoc_cpp="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/UploadOperationConfiguration.cpp"
    if [ -f "$uoc_cpp" ] && ! grep -q "upload_complete_hook" "$uoc_cpp"; then
        python3 - "$uoc_cpp" << 'PYEOF_HOOK_C'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
a1 = '  checksumOption = properties.get( "checksum_option", checksumOption );'
a2 = '  if ( full || checksumOption )'
assert a1 in t and a2 in t, f"Anchor missing in {p}"
t = t.replace(a1, a1 + '\n  uploadCompleteHook = properties.get( "upload_complete_hook", uploadCompleteHook );', 1)
t = t.replace(a2, '  if ( full || !uploadCompleteHook.empty() )\n  {\n    properties.add( "upload_complete_hook", uploadCompleteHook );\n  }\n\n' + a2, 1)
p.write_text(t)
PYEOF_HOOK_C
    fi
    tuo_hpp="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/TargetUploadOperation.hpp"
    if [ -f "$tuo_hpp" ] && ! grep -q "targetIdV" "$tuo_hpp"; then
        python3 - "$tuo_hpp" << 'PYEOF_HOOK_T'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
if "#include <arinc_615a/TargetId.hpp>" not in t:
    inc = "#include <arinc_615a/target/UploadOperationHandler.hpp>"
    assert inc in t, f"Include anchor missing in {p}"
    t = t.replace(
        inc,
        "#include <arinc_615a/TargetId.hpp>\n\n" + inc,
        1,
    )
anchor = "//! THA configuration\n    const UploadOperationConfiguration &configurationV;"
assert anchor in t, f"Anchor missing in {p}"
t = t.replace(
    anchor,
    anchor + "\n\n    //! Target ID (for the post-upload hook argv).\n    Arinc615a::TargetId targetIdV;",
    1,
)
p.write_text(t)
PYEOF_HOOK_T
    fi
    tuo_cpp="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/TargetUploadOperation.cpp"
    if [ -f "$tuo_cpp" ] && ! grep -q "uploadCompleteHook" "$tuo_cpp"; then
        python3 - "$tuo_cpp" << 'PYEOF_HOOK_F'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
ctor = "  TargetOperation{ std::move( finished ), ioContext },\n  configurationV{ configuration },"
fin = '    description );\n  finished();\n}'
assert ctor in t and fin in t, f"Anchor missing in {p}"
t = t.replace(ctor, ctor + "\n  targetIdV{ targetId },", 1)
if "#include <sys/wait.h>" not in t:
    inc = "#include <spdlog/spdlog.h>"
    assert inc in t, f"Include anchor missing in {p}"
    t = t.replace(
        inc,
        "#include <cstdio>\n#include <sys/wait.h>\n#include <unistd.h>\n\n" + inc,
        1,
    )
hook_block = """    description );
  if ( ( Arinc615a::FinalStatus::Completed == finalStatus ) && !configurationV.uploadCompleteHook.empty() )
  {
    const std::string hookPath{ configurationV.uploadCompleteHook };
    const std::string targetStr{ targetIdV.toString() };
    const std::string dirStr{ configurationV.directory.string() };
    SPDLOG_INFO( "Running upload-complete hook '{}' for target '{}' in '{}'", hookPath, targetStr, dirStr );
    std::fflush( nullptr );
    const pid_t pid{ ::fork() };
    if ( 0 == pid )
    {
      char * const argv[]{
        const_cast< char * >( hookPath.c_str() ),
        const_cast< char * >( targetStr.c_str() ),
        const_cast< char * >( dirStr.c_str() ),
        nullptr };
      ::execv( hookPath.c_str(), argv );
      ::_exit( 127 );
    }
    else if ( pid > 0 )
    {
      int wstatus{ 0 };
      (void)::waitpid( pid, &wstatus, 0 );
      const int hookRc{ WIFEXITED( wstatus ) ? WEXITSTATUS( wstatus ) : -1 };
      if ( 0 != hookRc )
      {
        SPDLOG_WARN( "Upload-complete hook exited with {}", hookRc );
      }
      else
      {
        SPDLOG_INFO( "Upload-complete hook exited with 0" );
      }
    }
    else
    {
      SPDLOG_WARN( "Failed to fork upload-complete hook '{}'", hookPath );
    }
  }
  finished();
}"""
t = t.replace(fin, hook_block, 1)
p.write_text(t)
PYEOF_HOOK_F
    fi
}

# Binaries to ship on target (names from app/*/CMakeLists.txt):
#  - arinc_615a_test_tha: the THA itself (RUNTIME_DEPENDENCY_SET test in upstream,
#    but we ship it as primary payload — it is the demo's server).
#  - arinc_615a_operation + arinc_615a_download_request_file + 8 arinc_665 tools:
#    same CLI surface as native, useful for on-target inspection.
# GUI targets self-skip without Qt6; unit tests are not shipped.
ARINC_615A_BINS = "arinc_615a_test_tha arinc_615a_operation arinc_615a_download_request_file"
ARINC_665_BINS = "arinc_665_ls arinc_665_print_xml arinc_665_print_load arinc_665_print_media_set arinc_665_media_set_compiler arinc_665_media_set_check arinc_665_media_set_decompiler arinc_665_media_set_manager"

do_install() {
    install -d ${D}${bindir}
    for prog in ${ARINC_615A_BINS} ${ARINC_665_BINS}; do
        bin="$(find ${B} -name "${prog}" -type f -executable | head -n 1)"
        if [ -z "${bin}" ]; then
            bbfatal "${prog} was not built; check that its app subdirectory was configured"
        fi
        install -m 0755 "${bin}" ${D}${bindir}/
    done

    # JSON template: shipped at ${sysconfdir}/arinc-615a/ so the image or the
    # operator can copy it to /var/lib/arinc-615a/arinc_615a_test_tha.json and
    # edit ports without touching the read-only config package. The upstream
    # template is copied by CMake's configure_file into ${B}, but we install
    # from the source tree to keep the pristine template.
    install -d ${D}${sysconfdir}/arinc-615a
    install -m 0644 ${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/arinc_615a_test_tha.json.template \
        ${D}${sysconfdir}/arinc-615a/arinc_615a_test_tha.json.template

    # Demo hook (default OFF in JSON; enable via upload_complete_hook).
    install -m 0755 ${UNPACKDIR}/upload-complete-hook.sh ${D}${bindir}/upload-complete-hook.sh

    # Document the CWD convention for the Upload directory (relative ./UPLOAD
    # in the JSON resolves against this). The directory itself and the
    # placeholder file are installed by the image recipe (arinc-dataload-image.bb),
    # not here, so that the image can decide whether to ship the placeholder.
}

FILES:${PN} += "${sysconfdir}/arinc-615a/arinc_615a_test_tha.json.template"

# The THA links the same libs as the native tools; OE's shlib handling adds the
# runtime deps automatically (libboost_program_options, libspdlog, libxml++-5.0, …).
# No manual RDEPENDS needed.
