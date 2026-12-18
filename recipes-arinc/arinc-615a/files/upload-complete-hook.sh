#!/bin/sh
# SPDX-License-Identifier: MIT
# ARINC 615A demo post-upload hook (target side, BusyBox applets only).
#
# Called by arinc_615a_test_tha after a Completed Upload as:
#   upload-complete-hook.sh <target-id> <upload-dir>
# e.g.:
#   upload-complete-hook.sh ABCDEF_123 /var/lib/arinc-615a/UPLOAD
#
# Does (demo-only, no flashing):
#   - list received files + sha256sum each
#   - cat hello.txt
#   - install-copy to INSTALLED/<target-id>/ (sibling of UPLOAD dir)
#
# All output is prefixed with HOOK: so it is greppable in tha-debug.log.
# The same lines are written to DOWNLOAD/hook.log (sibling of UPLOAD dir, when
# it exists) so the host can fetch them with an Operator Defined Download.
# Always exits 0: a hook failure must never fail the Completed operation.
# Uses only BusyBox applets: echo, ls, sha256sum, cat, mkdir, cp, date, dirname.

set -eu

TARGET_ID="${1:-unknown}"
UPLOAD_DIR="${2:-.}"

# DOWNLOAD/hook.log is rewritten on every run; without a DOWNLOAD dir only
# stdout is used.
DOWNLOAD_DIR="$(dirname "${UPLOAD_DIR}")/DOWNLOAD"
HOOK_LOG=""
if [ -d "${DOWNLOAD_DIR}" ]; then
	HOOK_LOG="${DOWNLOAD_DIR}/hook.log"
	: > "${HOOK_LOG}" 2>/dev/null || HOOK_LOG=""
fi

log() {
	echo "HOOK: $*"
	if [ -n "${HOOK_LOG}" ]; then
		echo "HOOK: $*" >> "${HOOK_LOG}" 2>/dev/null || true
	fi
}

log "upload-complete target=${TARGET_ID} dir=${UPLOAD_DIR}"

if [ ! -d "${UPLOAD_DIR}" ]; then
	log "upload dir missing: ${UPLOAD_DIR} (nothing to check)"
	exit 0
fi

log "listing ${UPLOAD_DIR}:"
# shellcheck disable=SC2012
ls -l "${UPLOAD_DIR}" 2>&1 | while IFS= read -r line; do
	log "ls: ${line}"
done

# sha256sum each regular file
for f in "${UPLOAD_DIR}"/*; do
	[ -e "$f" ] || continue
	if [ -f "$f" ]; then
		if command -v sha256sum >/dev/null 2>&1; then
			sum="$(sha256sum "$f" 2>/dev/null || echo "FAILED $f")"
			log "sha256: ${sum}"
		else
			log "sha256sum applet missing, skipping check for $f"
		fi
	fi
done

# payload content
if [ -f "${UPLOAD_DIR}/hello.txt" ]; then
	log "hello.txt content:"
	cat "${UPLOAD_DIR}/hello.txt" 2>&1 | while IFS= read -r line; do
		log "hello.txt: ${line}"
	done
else
	log "hello.txt missing in ${UPLOAD_DIR}"
fi

# install-copy: sibling INSTALLED/<target-id>/ (e.g. /var/lib/arinc-615a/INSTALLED/ABCDEF_123/)
PARENT_DIR="$(dirname "${UPLOAD_DIR}")"
INSTALLED_DIR="${PARENT_DIR}/INSTALLED/${TARGET_ID}"
if mkdir -p "${INSTALLED_DIR}" 2>/dev/null; then
	if cp "${UPLOAD_DIR}"/* "${INSTALLED_DIR}/" 2>/dev/null; then
		log "installed copy to ${INSTALLED_DIR}/"
		# shellcheck disable=SC2012
		ls -l "${INSTALLED_DIR}" 2>&1 | while IFS= read -r line; do
			log "installed: ${line}"
		done
	else
		log "copy to ${INSTALLED_DIR}/ failed (non-fatal)"
	fi
else
	log "mkdir ${INSTALLED_DIR} failed (non-fatal)"
fi

if command -v date >/dev/null 2>&1; then
	log "done at $(date -u +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date)"
else
	log "done"
fi

exit 0
