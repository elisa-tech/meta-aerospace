# SPDX-License-Identifier: MIT
# Shared upstream sources, FetchContent offline wiring, and portability/protocol
# source adjustments for arinc-615a (target) and arinc-615a-native (host).
# Built from all seven Thomas Vogt repositories composed via CMake FetchContent
# (see docs/README.arinc-dataload.md).

HOMEPAGE = "https://git.thomas-vogt.de/avionics/arinc-615a"
LICENSE = "MPL-2.0"
# All seven repositories carry the same MPL-2.0 LICENSE file.
LIC_FILES_CHKSUM = "file://LICENSE;md5=815ca599c9df247a0c7f619bab123dad"

PV = "1.0+git"

# Upstream is main-only with no tags: pin every checkout, no AUTOREV.
# destsuffix= keeps the seven checkouts in sibling directories; without it they
# all default to ${WORKDIR}/git and clobber each other.
SRC_URI = " \
    git://git.thomas-vogt.de/avionics/arinc-615a.git;protocol=https;branch=main;name=arinc_615a;destsuffix=arinc_615a \
    git://git.thomas-vogt.de/avionics/arinc-665.git;protocol=https;branch=main;name=arinc_665;destsuffix=arinc_665 \
    git://git.thomas-vogt.de/avionics/arinc-649.git;protocol=https;branch=main;name=arinc_649;destsuffix=arinc_649 \
    git://git.thomas-vogt.de/thomas-vogt/helper.git;protocol=https;branch=main;name=helper;destsuffix=helper \
    git://git.thomas-vogt.de/thomas-vogt/tftp.git;protocol=https;branch=main;name=tftp;destsuffix=tftp \
    git://git.thomas-vogt.de/thomas-vogt/commands.git;protocol=https;branch=main;name=commands;destsuffix=commands \
    git://git.thomas-vogt.de/thomas-vogt/qt-icon-resources.git;protocol=https;branch=main;name=qt_icon_resources;destsuffix=qt_icon_resources \
"
SRCREV_arinc_615a = "44f816d9b8f1e792515b99c26cc7795aa1d08608"
SRCREV_arinc_665 = "b2ffa0ad4f8209b6f9589fe7dbe762f7ba19f0c6"
SRCREV_arinc_649 = "d8ed3e430391cc9b49aa7f81e8515e59529900ae"
SRCREV_helper = "5c2fbe803effdb6e85ecb5a507c1f1297acf5771"
SRCREV_tftp = "b25aa740bec566116b5f42d718a751a21dc9f165"
SRCREV_commands = "ccd331911badff188dd53f3ce80b78e721234363"
SRCREV_qt_icon_resources = "d2bb9afff2943317deea26bd2d6fc76cd9605af3"
SRCREV_FORMAT = "arinc_615a"

S = "${UNPACKDIR}/arinc_615a"

# Satisfy every FetchContent_Declare offline. The suffixes must match the
# declared names byte-for-byte (helper qt_icon_resources arinc_649 arinc_665
# tftp commands, as in arinc-615a/CMakeLists.txt); a wrong suffix is
# silently ignored and the build hits the network (GIT_TAG main).
# Paths are UNPACKDIR-based: on wrynose the fetcher unpacks destsuffix dirs
# under UNPACKDIR (do_unpack rejects S under WORKDIR), so S and these -D paths
# must agree there.
EXTRA_OECMAKE = " \
    -DFETCHCONTENT_FULLY_DISCONNECTED=ON \
    -DFETCHCONTENT_SOURCE_DIR_HELPER=${UNPACKDIR}/helper \
    -DFETCHCONTENT_SOURCE_DIR_QT_ICON_RESOURCES=${UNPACKDIR}/qt_icon_resources \
    -DFETCHCONTENT_SOURCE_DIR_ARINC_649=${UNPACKDIR}/arinc_649 \
    -DFETCHCONTENT_SOURCE_DIR_ARINC_665=${UNPACKDIR}/arinc_665 \
    -DFETCHCONTENT_SOURCE_DIR_TFTP=${UNPACKDIR}/tftp \
    -DFETCHCONTENT_SOURCE_DIR_COMMANDS=${UNPACKDIR}/commands \
"

arinc_615a_patch_common() {
    # Upstream demands CMake >= 4.4 in every CMakeLists.txt (151 occurrences
    # across all seven trees); wrynose ships CMake 4.3.1. Lower the floor in place
    # A sed survives re-pins across the seven sibling checkouts.
    for repo in arinc_615a arinc_665 arinc_649 helper tftp commands qt_icon_resources; do
        grep -rl --exclude-dir=.git 'cmake_minimum_required( VERSION 4.4 )' "${UNPACKDIR}/${repo}" | while read -r f; do
            sed -i 's/cmake_minimum_required( VERSION 4.4 )/cmake_minimum_required( VERSION 3.28 )/' "$f"
        done
    done

    # CMake 4.3.1 does not support FILE_SET TYPE "SOURCES" (added in 4.4);
    # only "HEADERS" and "CXX_MODULES" are allowed. Rewrite private FILE_SET SOURCES
    # blocks to plain PRIVATE for 4.3 while keeping FILE_SET HEADERS intact.
    for repo in arinc_615a arinc_665 arinc_649 helper tftp commands qt_icon_resources; do
        find "${UNPACKDIR}/${repo}" -name "CMakeLists.txt" | while IFS= read -r f; do
            if grep -q "FILE_SET SOURCES" "$f"; then
                python3 - "$f" << 'PYEOF'
import pathlib, re, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
t = re.sub(r'^[ \t]*FILE_SET SOURCES\s*\n[ \t]*FILES\s*\n', '', t, flags=re.MULTILINE)
p.write_text(t)
PYEOF
            fi
        done
    done

    # Boost 1.90 (wrynose) removed boost/asio/fwd.hpp; modular asio headers
    # already pull the needed declarations.
    grep -rl --include="*.hpp" --include="*.cpp" "boost/asio/fwd.hpp" "${UNPACKDIR}" 2>/dev/null | while IFS= read -r f; do
        sed -i -e '/boost\/asio\/fwd.hpp/d' "$f"
    done

    # GCC 14.2 (trixie host for -native) lacks std::list std::from_range ctor in
    # TargetInformation.cpp; portable loop works on both GCC 14 and target GCC 15.
    tgt_cpp="${UNPACKDIR}/arinc_615a/lib/arinc_615a/find/TargetInformation.cpp"
    if grep -q "std::from_range" "$tgt_cpp"; then
        python3 - "$tgt_cpp" << 'PYEOF2'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
old = "return targetsAddressInformation( TargetsAddressInformation{ std::from_range, information | std::views::values } );"
new = "TargetsAddressInformation tmp; for (const auto &v : information | std::views::values) tmp.push_back(v); return targetsAddressInformation(tmp);"
t = p.read_text()
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF2
    elif ! grep -q "TargetsAddressInformation tmp;" "$tgt_cpp"; then
        bbfatal "Expected upstream anchor missing in ${tgt_cpp}"
    fi

    # Same GCC 14.2 std::from_range gap in arinc-649 test data.
    t11_cpp="${UNPACKDIR}/arinc_649/lib/arinc_649/test/Arinc649TestData.cpp"
    if grep -q "std::from_range" "$t11_cpp"; then
        python3 - "$t11_cpp" << 'PYEOF3'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
old = "static const std::vector< std::uint8_t > Arinc649TestData_t11a{\n    std::from_range,\n    std::ranges::iota_view( 0, 256 ) };"
new = "static const std::vector< std::uint8_t > Arinc649TestData_t11a = []{ std::vector< std::uint8_t > v; for ( int i = 0; i < 256; ++i ) v.push_back( static_cast< std::uint8_t >( i ) ); return v; }();"
t = p.read_text()
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF3
    elif ! grep -q "Arinc649TestData_t11a = \[\]" "$t11_cpp"; then
        bbfatal "Expected upstream anchor missing in ${t11_cpp}"
    fi

    # UPSTREAM BUG: test THA denies Upload whenever the upload
    # directory EXISTS — missing `!` vs sibling Media/OperatorDownload handlers.
    tha_cpp="${UNPACKDIR}/arinc_615a/app/arinc_615a_test_tha/arinc_615a_test_tha.cpp"
    if grep -q 'if ( std::filesystem::is_directory( opConfig.directory )' "$tha_cpp"; then
        python3 - "$tha_cpp" << 'PYEOF4'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
old = "if ( std::filesystem::is_directory( opConfig.directory )"
new = "if ( !std::filesystem::is_directory( opConfig.directory )"
t = p.read_text()
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF4
    elif ! grep -q 'if ( !std::filesystem::is_directory( opConfig.directory )' "$tha_cpp"; then
        bbfatal "Expected upstream anchor missing in ${tha_cpp}"
    fi

    # QEMU/SLIRP decoupling: when --server-port moves the host TFTP server
    # off :59 (e.g. 6969), upstream also aims initial RRQ and load-list WRQ at
    # tftpServerPort (looping back to the host itself). Per ARINC 615A, initial
    # target contact always targets well-known :59 (DefaultArinc615aTftpPort).
    opimpl_cpp="${UNPACKDIR}/arinc_615a/lib/arinc_615a/host/implementation/OperationImpl.cpp"
    if grep -q "endpoint{ targetAddress(), configurationV.tftpConfiguration.tftpServerPort }" "$opimpl_cpp"; then
        python3 - "$opimpl_cpp" << 'PYEOF5'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
old = ".remote( boost::asio::ip::udp::endpoint{ targetAddress(), configurationV.tftpConfiguration.tftpServerPort } )"
new = ".remote( boost::asio::ip::udp::endpoint{ targetAddress(), Arinc615a::DefaultArinc615aTftpPort } )"
t = p.read_text()
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF5
    elif ! grep -q "endpoint{ targetAddress(), Arinc615a::DefaultArinc615aTftpPort }" "$opimpl_cpp"; then
        bbfatal "Expected upstream anchor missing in ${opimpl_cpp}"
    fi

    upload_cpp="${UNPACKDIR}/arinc_615a/lib/arinc_615a/host/implementation/UploadOperationImpl.cpp"
    if grep -q "configuration().tftpConfiguration.tftpServerPort } )" "$upload_cpp"; then
        python3 - "$upload_cpp" << 'PYEOF7'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
if "#include <arinc_615a/Arinc615a.hpp>" not in t:
    inc = "#include <arinc_615a/Arinc615aException.hpp>"
    assert inc in t, f"Include anchor missing in {p}"
    t = t.replace(inc, "#include <arinc_615a/Arinc615a.hpp>\n" + inc, 1)
old = "configuration().tftpConfiguration.tftpServerPort } )"
new = "Arinc615a::DefaultArinc615aTftpPort } )"
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF7
    elif ! grep -q "Arinc615a::DefaultArinc615aTftpPort } )" "$upload_cpp"; then
        bbfatal "Expected upstream anchor missing in ${upload_cpp}"
    fi

    # Same decoupling for the Operator Defined Download answer file: without it
    # the host WRQs the answer file at its own --server-port.
    opdl_cpp="${UNPACKDIR}/arinc_615a/lib/arinc_615a/host/implementation/OperatorDefinedDownloadOperationImpl.cpp"
    if grep -q "configuration().tftpConfiguration.tftpServerPort } )" "$opdl_cpp"; then
        python3 - "$opdl_cpp" << 'PYEOF8'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
t = p.read_text()
if "#include <arinc_615a/Arinc615a.hpp>" not in t:
    inc = "#include <arinc_615a/Arinc615aException.hpp>"
    assert inc in t, f"Include anchor missing in {p}"
    t = t.replace(inc, "#include <arinc_615a/Arinc615a.hpp>\n" + inc, 1)
old = "configuration().tftpConfiguration.tftpServerPort } )"
new = "Arinc615a::DefaultArinc615aTftpPort } )"
assert old in t, f"Anchor missing in {p}"
p.write_text(t.replace(old, new, 1))
PYEOF8
    elif ! grep -q "Arinc615a::DefaultArinc615aTftpPort } )" "$opdl_cpp"; then
        bbfatal "Expected upstream anchor missing in ${opdl_cpp}"
    fi
}
