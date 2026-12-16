# SPDX-License-Identifier: MIT
# Native variant required by arinc-615a-native (ARINC 665 XML parsing goes through
# libxml++). Upstream meta-oe recipe has no BBCLASSEXTEND; adding it here is the
# smallest diff. Its native chain is complete: libxml2-native,
# glib-2.0-native (glib.inc), libsigc++-3-native and mm-common-native all exist,
# plus glibmm-native (glibmm_2.66.8, glibmm-2.4 API) via the sibling bbappend in this layer.
BBCLASSEXTEND = "native"
