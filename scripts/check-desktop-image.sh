#!/usr/bin/env bash
#
# check-desktop-image.sh — does a packaged desktop app really run? Starts the launcher of a built app image on a private
# virtual display, with a throwaway home, and looks at what it draws. Meant for the shrunk release image, where a green
# build proves little: ProGuard can remove a class that only reflection or a native library looks for.
#
# It passes when all of this holds:
#   1. Every class in the image's jars links, so the JVM has verified the shrunk bytecode. In a multi-release jar that
#      includes the classes for newer JDKs, up to the one that runs the check. With --baseline, the unshrunk image, a
#      class that misses only what the unshrunk app also lacks is no failure, and every other one is. Without it, missing
#      classes are listed but don't fail.
#   2. The app opens a window with real content in it, not one flat colour, and still runs and shows it some seconds
#      later, and again after the --input steps.
#   3. Its log has no VerifyError, NoClassDefFoundError, UnsatisfiedLinkError or other linkage error. With --baseline,
#      one that the unshrunk app logs too, about the same class, is only noted.
#   4. With --baseline, the last screen looks like the unshrunk app's after the same steps. This catches an error the app
#      swallows. What differs is always printed, and drawn in red in difference.png.
#
# Usage:
#   scripts/check-desktop-image.sh --out <dir> [options] <app image>
#
#   <app image>              the folder with bin/ and lib/app/, or its parent, such as
#                            <module>/build/compose/binaries/main-release/app. It may hold only one image
#   --out <dir>              where the screenshots, logs and link results go; files of an earlier run are replaced
#   --baseline <app image>   the unshrunk image, such as <module>/build/compose/binaries/main/app
#   --input <steps>          what to do once the window is up, so that code behind the first screen runs too. Steps are
#                            separated by ';': click X,Y | type TEXT | key NAME | wait SECONDS. X,Y are pixels of
#                            window.png, and NAME is a java.awt.event.KeyEvent name without VK_, such as ENTER or TAB.
#                            TEXT is everything up to the next ';', in printable ASCII; write \; for a ; and \\ for a \
#   --java-option <option>   a JVM option for the app, repeatable; no spaces. {home} stands for the throwaway home
#   --env <NAME=value>       an environment variable for the app, repeatable; {home} as above
#   --arg <argument>         an argument for the app, repeatable
#   --timeout <seconds>      how long the first content may take (default 60)
#   --settle <seconds>       how long the app must then keep running (default 6)
#   --tolerance <percent>    how much of the app's window may differ from the baseline's (default 0.01, which allows a
#                            blinking caret and not a line of text). Up to 50 pixels may always differ, so that a caret
#                            passes in a small window too; 0 allows none. Raise it for an animation or a clock
#   --tool-timeout <seconds>  how long linking the classes, or sending the input without its waits, may take (default 300)
#
# Needs Linux with Xvfb, python3 and a JDK (JAVA_HOME, else java on PATH) at least as new as the app's classes.
#
# Exit: 0 passed, 1 the app failed the check, 2 usage or a missing tool, 3 Xvfb is not installed.
set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"

case "${1:-}" in
  -h|--help) awk 'NR > 2 && !/^#/ { exit } NR > 2 { sub(/^# ?/, ""); print }' "$HERE/check-desktop-image.sh"; exit 0 ;;
esac
command -v python3 >/dev/null 2>&1 || { echo "check-desktop-image: python3 is not installed" >&2; exit 2; }
exec python3 -I "$HERE/lib/desktop-image/check.py" "$@"
