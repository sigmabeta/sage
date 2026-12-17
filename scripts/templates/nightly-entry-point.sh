#!/bin/sh
# SAGE nightly entry point. Byte-identical in every scripts/nightly.sh: runs sage/scripts/nightly.sh. See sage/scripts/README.md.
s="$(dirname "$0")/../sage/scripts/$(basename "$0")"; [ -f "$s" ] || { echo "error: sage/scripts/$(basename "$0") is missing: the SAGE submodule is not initialised, or is too old to have it." >&2; echo "       run: git submodule update --init sage" >&2; exit 2; }; exec bash "$s" "$@"
