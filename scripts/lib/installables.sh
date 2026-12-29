#!/usr/bin/env bash
#
# installables.sh — validate and collect one Installable's artifacts, shared by nightly.sh and oneoff.sh.
# Sourced, never executed. Runs under bash 3.2 and bash 5.
#
# The caller declares PART_NAMES and PART_FILES arrays. On success installable_collect appends the
# part names and their files to them. On failure it sets INSTALLABLE_ERROR (without an "error: "
# prefix) and returns 1.

# installable_collect <kind> <artdir>
#   APK: requires exactly two files directly under <artdir>, one ending -arm64-v8a.apk and one
#        ending -x86_64.apk, with no universal or other APK. Appends apk-arm64-v8a first, then
#        apk-x86_64.
#   RPM: requires exactly one *.rpm. Appends rpm.
installable_collect() {
  local kind="$1" artdir="$2" f count found found_list arm64 x86_64 other
  INSTALLABLE_ERROR=""
  case "$kind" in
    apk)
      count=0
      found_list=""
      arm64=""
      x86_64=""
      other=0
      for f in "$artdir"/*.apk; do
        [ -f "$f" ] || continue
        case "$f" in
          *';'*|*'"'*)
            INSTALLABLE_ERROR="artifact path contains an unsafe character (';' or double quote): $f"
            return 1 ;;
        esac
        count=$((count + 1))
        found_list="${found_list:+$found_list, }${f##*/}"
        case "$f" in
          *-arm64-v8a.apk)
            if [ -z "$arm64" ]; then arm64="$f"; else other=1; fi ;;
          *-x86_64.apk)
            if [ -z "$x86_64" ]; then x86_64="$f"; else other=1; fi ;;
          *) other=1 ;;
        esac
      done
      if [ "$count" -ne 2 ] || [ "$other" -ne 0 ] || [ -z "$arm64" ] || [ -z "$x86_64" ]; then
        INSTALLABLE_ERROR="expected exactly one APK ending -arm64-v8a.apk and one ending -x86_64.apk in $artdir (no universal APK), found $count: ${found_list:-none}; set abiApks = true in sageAndroidApp"
        return 1
      fi
      PART_NAMES[${#PART_NAMES[@]}]="apk-arm64-v8a"
      PART_FILES[${#PART_FILES[@]}]="$arm64"
      PART_NAMES[${#PART_NAMES[@]}]="apk-x86_64"
      PART_FILES[${#PART_FILES[@]}]="$x86_64"
      ;;
    rpm)
      count=0
      found=""
      for f in "$artdir"/*.rpm; do
        [ -f "$f" ] || continue
        case "$f" in
          *';'*|*'"'*)
            INSTALLABLE_ERROR="artifact path contains an unsafe character (';' or double quote): $f"
            return 1 ;;
        esac
        count=$((count + 1))
        found="$f"
      done
      if [ "$count" -ne 1 ]; then
        INSTALLABLE_ERROR="expected exactly one rpm artifact in $artdir, found $count"
        return 1
      fi
      PART_NAMES[${#PART_NAMES[@]}]="rpm"
      PART_FILES[${#PART_FILES[@]}]="$found"
      ;;
    *)
      INSTALLABLE_ERROR="unknown Installable kind: $kind"
      return 1
      ;;
  esac
  return 0
}
