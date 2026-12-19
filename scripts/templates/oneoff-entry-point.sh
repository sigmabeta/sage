#!/bin/sh
# SAGE one-off build entry point. Byte-identical in every scripts/oneoff.sh: runs sage/scripts/oneoff.sh. See sage/scripts/README.md.
s="$(dirname "$0")/../sage/scripts/$(basename "$0")"; [ -f "$s" ] || { echo "error: sage/scripts/$(basename "$0") is missing: the SAGE submodule is not initialised, or is too old to have it." >&2; echo "       run: git submodule update --init sage" >&2; exit 2; }; exec bash "$s" "$@"
