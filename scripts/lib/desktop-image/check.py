"""The work of check-desktop-image.sh, which documents what is checked and the options."""
import argparse
import glob
import mmap
import os
import re
import select
import shutil
import signal
import struct
import subprocess
import sys
import tempfile
import time
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
WIDTH, HEIGHT = 1600, 1000
# Anti-aliased text alone has more colours than this; an empty window has one or two.
CONTENT_COLOURS = 12
LINKAGE_ERROR = re.compile(
    r"\b(VerifyError|NoClassDefFoundError|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|UnsatisfiedLinkError"
    r"|NoSuchMethodException|NoSuchFieldException|AbstractMethodError|IllegalAccessError|IncompatibleClassChangeError"
    r"|InstantiationError|ClassFormatError|BootstrapMethodError|ExceptionInInitializerError|ServiceConfigurationError"
    r"|LinkageError)\b"
)


class Failure(Exception):
    """The app failed the check."""


class Unusable(Exception):
    """The check could not be made."""


def app_image(path):
    """The image at `path`, or the only one directly inside it."""
    for candidate in [path] + sorted(glob.glob(os.path.join(glob.escape(path), "*"))):
        if os.path.isdir(os.path.join(candidate, "bin")) and os.path.isdir(os.path.join(candidate, "lib", "app")):
            return os.path.abspath(candidate)
    raise Unusable(f"no app image (a folder with bin/ and lib/app/) at {path}")


def launcher(image):
    found = [f for f in glob.glob(os.path.join(glob.escape(image), "bin", "*")) if os.access(f, os.X_OK)]
    if len(found) != 1:
        raise Unusable(f"expected one launcher in {image}/bin, found {len(found)}")
    return found[0]


def java():
    home = os.environ.get("JAVA_HOME")
    found = os.path.join(home, "bin", "java") if home else shutil.which("java")
    if not found or not os.access(found, os.X_OK):
        raise Unusable("no java: set JAVA_HOME to a JDK or put java on PATH")
    return found


# --- Linking -----------------------------------------------------------------------------------------------------


def link(image, report):
    """Links every class of `image`; returns {class: (error, the class it misses or "")}."""
    result = subprocess.run(
        [java(), os.path.join(HERE, "LinkClasses.java"), os.path.join(image, "lib", "app")],
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, universal_newlines=True)
    with open(report, "w") as f:
        f.write(result.stdout + result.stderr)
    if result.returncode != 0:
        raise Unusable(f"the classes could not be linked, see {report}: {result.stderr.strip()[-300:]}")
    rows = (line.split("\t") for line in result.stdout.splitlines() if "\t" in line)
    return {name: (error, missing) for name, error, missing in rows}


def class_names(image):
    names = set()
    for jar in glob.glob(os.path.join(glob.escape(image), "lib", "app", "*.jar")):
        with zipfile.ZipFile(jar) as z:
            names.update(n[:-6].replace("/", ".") for n in z.namelist() if n.endswith(".class"))
    return names


def check_links(image, baseline, out):
    broken = link(image, os.path.join(out, "links.txt"))
    if baseline:
        before, present = link(baseline, os.path.join(out, "baseline-links.txt")), class_names(baseline)
        failed = [name for name, (_, missing) in broken.items() if name not in before or missing in present]
    else:
        failed = [name for name, (_, missing) in broken.items() if not missing]
    if failed:
        lines = [f"  {name}: {broken[name][0]} {broken[name][1]}".rstrip() for name in sorted(failed)]
        more = [f"  and {len(lines) - 10} more"] if len(lines) > 10 else []
        raise Failure("\n".join([f"{len(failed)} classes do not link:"] + lines[:10] + more))
    print(f"links: ok ({len(broken)} classes miss optional ones)", flush=True)


# --- The display -------------------------------------------------------------------------------------------------


def stop(process):
    """Stops a process started in a session of its own, with everything it started."""
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(process.pid, sig)
        except (ProcessLookupError, PermissionError):
            pass
        try:
            process.wait(10)
        except subprocess.TimeoutExpired:
            continue
    # A child may outlive a launcher that has already ended.
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass


class Display:
    """A private Xvfb whose frame buffer is a file, so nothing else is needed to see what was drawn."""

    def __init__(self, work):
        frames = os.path.join(work, "frames")
        os.mkdir(frames)
        # No cursor: moving it would look like a change on the screen.
        reader, writer = os.pipe()
        self.process = subprocess.Popen(
            ["Xvfb", "-displayfd", str(writer), "-screen", "0", f"{WIDTH}x{HEIGHT}x24", "-fbdir", frames,
             "-nocursor", "-nolisten", "tcp"],
            pass_fds=[writer], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        os.close(writer)
        try:
            ready = select.select([reader], [], [], 20)[0]
            number = os.read(reader, 16).decode().strip() if ready else ""
            if not number:
                raise Unusable("Xvfb did not start")
            self.name = ":" + number
            with open(os.path.join(frames, "Xvfb_screen0"), "rb") as f:
                self.buffer = mmap.mmap(f.fileno(), 0, prot=mmap.PROT_READ)
        except BaseException:
            stop(self.process)
            raise
        finally:
            os.close(reader)
        # An XWD file: its header size, bytes per line and colour map size, then the pixels as blue, green, red, unused.
        header = struct.unpack(">25I", self.buffer[:100])
        self.offset, self.stride = header[0] + header[19] * 12, header[12]

    def screen(self):
        return Screen([self.buffer[start:start + WIDTH * 4]
                       for start in range(self.offset, self.offset + HEIGHT * self.stride, self.stride)])


class Screen:
    def __init__(self, rows):
        self.rows = rows

    def colours(self):
        return len({row[x:x + 3] for row in self.rows[::4] for x in range(0, WIDTH * 4, 16)})

    def difference(self, other):
        """The percentage of pixels, of every second one each way, that clearly differ."""
        differing = 0
        for a, b in zip(self.rows[::2], other.rows[::2]):
            if a != b:
                differing += sum(
                    any(abs(p - q) > 16 for p, q in zip(a[x:x + 3], b[x:x + 3])) for x in range(0, WIDTH * 4, 8))
        return 100 * differing / (len(self.rows[::2]) * (WIDTH // 2))

    def save(self, path):
        def chunk(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

        body = bytearray()
        for row in self.rows:
            rgb = bytearray(WIDTH * 3)
            rgb[0::3], rgb[1::3], rgb[2::3] = row[2::4], row[1::4], row[0::4]
            body += b"\0" + rgb
        with open(path, "wb") as f:
            f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">2I5B", WIDTH, HEIGHT, 8, 2, 0, 0, 0))
                    + chunk(b"IDAT", zlib.compress(bytes(body))) + chunk(b"IEND", b""))


# --- Running the app ---------------------------------------------------------------------------------------------


def environment(work, display, options):
    """Only what the app needs: nothing of the caller's display, session bus or folders."""
    home = os.path.join(work, "home")
    runtime = os.path.join(work, "runtime")
    os.mkdir(home)
    os.mkdir(runtime, 0o700)
    env = {"PATH": os.environ["PATH"], "LANG": "C.UTF-8", "HOME": home, "XDG_RUNTIME_DIR": runtime, "DISPLAY": display}
    if "JAVA_HOME" in os.environ:
        env["JAVA_HOME"] = os.environ["JAVA_HOME"]
    for name in ("CONFIG", "DATA", "CACHE", "STATE"):
        env[f"XDG_{name}_HOME"] = os.path.join(home, name.lower())
    java_options = [f"-Duser.home={home}", f"-Djava.io.tmpdir={runtime}"] + options.java_option
    env["JAVA_TOOL_OPTIONS"] = " ".join(o.replace("{home}", home) for o in java_options)
    for assignment in options.env:
        name, value = assignment.split("=", 1)
        env[name] = value.replace("{home}", home)
    return env


def run(image, options, prefix):
    """Starts the app of `image`, checks its window and log, and returns its last screen."""
    log_path = os.path.join(options.out, prefix + "app.log")
    work = tempfile.mkdtemp(prefix="desktop-image-")
    display = app = None
    try:
        display = Display(work)
        env = environment(work, display.name, options)
        started = time.monotonic()
        with open(log_path, "wb") as log:
            app = subprocess.Popen([launcher(image)] + options.arg, env=env, cwd=env["HOME"], stdin=subprocess.DEVNULL,
                                   stdout=log, stderr=log, start_new_session=True)

        def show(name):
            """Lets the app run on for a while, then checks and saves what it shows."""
            deadline = time.monotonic() + options.settle
            while time.monotonic() < deadline and app.poll() is None:
                time.sleep(0.1)
            screen = display.screen()
            screen.save(os.path.join(options.out, prefix + name))
            check_log(log_path)
            if app.poll() is not None:
                raise Failure(f"the app ended by itself with exit code {app.returncode}, see {log_path}")
            if screen.colours() < CONTENT_COLOURS:
                raise Failure(f"the window went blank, see {prefix}{name}")
            return screen

        while display.screen().colours() < CONTENT_COLOURS:
            if app.poll() is not None or time.monotonic() - started > options.timeout:
                display.screen().save(os.path.join(options.out, prefix + "window.png"))
                check_log(log_path)
                if app.poll() is not None:
                    raise Failure(f"the app ended before it drew anything, with exit code {app.returncode}, see {log_path}")
                raise Failure(f"no window with content after {options.timeout:g} seconds, see {log_path}")
            time.sleep(0.05)
        print(f"{prefix}window: content after {time.monotonic() - started:.1f} s", flush=True)
        screen = show("window.png")
        if options.input:
            before = screen
            drive(options.input, env, log_path)
            screen = show("after-input.png")
            if screen.difference(before) == 0:
                raise Failure("the --input steps changed nothing on the screen")
        return screen
    finally:
        for process in (app, display and display.process):
            if process:
                stop(process)
        shutil.rmtree(work, ignore_errors=True)


def drive(steps, env, log_path):
    result = subprocess.run(
        [java(), os.path.join(HERE, "DriveInput.java"), steps],
        env={k: v for k, v in env.items() if k != "JAVA_TOOL_OPTIONS"},
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
    if result.returncode != 0:
        check_log(log_path)
        raise Unusable(f"the --input steps failed: {result.stdout.strip()[-500:]}")


def check_log(path):
    with open(path, errors="replace") as log:
        lines = [line.strip() for line in log if LINKAGE_ERROR.search(line)]
    if lines:
        raise Failure("\n".join([f"linkage errors in {path}:"] + ["  " + line[:300] for line in lines[:5]]))


def arguments():
    parser = argparse.ArgumentParser(prog="check-desktop-image.sh", allow_abbrev=False)
    parser.add_argument("image")
    parser.add_argument("--out", required=True)
    parser.add_argument("--baseline")
    parser.add_argument("--input")
    parser.add_argument("--java-option", action="append", default=[])
    parser.add_argument("--env", action="append", default=[])
    parser.add_argument("--arg", action="append", default=[])
    parser.add_argument("--timeout", type=float, default=60)
    parser.add_argument("--settle", type=float, default=6)
    parser.add_argument("--tolerance", type=float, default=2)
    # argparse takes a value that starts with a dash, as JVM options do, for an option unless "=" ties it to its own.
    given, tied = iter(sys.argv[1:]), []
    for argument in given:
        value = next(given, None) if argument in ("--java-option", "--arg") else None
        tied.append(argument if value is None else f"{argument}={value}")
    options = parser.parse_args(tied)
    if any(re.search(r"\s", option) for option in options.java_option):
        parser.error("a --java-option can't hold a space")
    if any("=" not in assignment for assignment in options.env):
        parser.error("--env needs NAME=value")
    return options


def main():
    options = arguments()
    if not shutil.which("Xvfb"):
        print("check-desktop-image: Xvfb is not installed, so no window can be opened", file=sys.stderr)
        return 3
    # So that a stopped check still stops the app and the display.
    for sig in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
        signal.signal(sig, lambda number, _: sys.exit(128 + number))
    try:
        image = app_image(options.image)
        baseline = app_image(options.baseline) if options.baseline else None
        os.makedirs(options.out, exist_ok=True)
        for name in ("links.txt", "app.log", "window.png", "after-input.png"):
            for prefix in ("", "baseline-"):
                if os.path.exists(os.path.join(options.out, prefix + name)):
                    os.remove(os.path.join(options.out, prefix + name))
        failures = []
        expected = None
        if baseline:
            try:
                expected = run(baseline, options, "baseline-")
            except Failure as failure:
                raise Failure(f"the unshrunk app failed too, so this says nothing about shrinking: {failure}")
        # A class that doesn't link and what the app then does are both worth knowing.
        try:
            check_links(image, baseline, options.out)
        except Failure as failure:
            failures.append(str(failure))
        try:
            screen = run(image, options, "")
            if expected:
                difference = screen.difference(expected)
                print(f"screens: {difference:.2f}% differs from the baseline", flush=True)
                if difference > options.tolerance:
                    raise Failure(f"the last screen differs from the baseline's by {difference:.1f}%, see {options.out}")
        except Failure as failure:
            failures.append(str(failure))
        if failures:
            raise Failure("\n".join(failures))
    except Failure as failure:
        print(f"check-desktop-image: FAIL\n{failure}", file=sys.stderr)
        return 1
    except Unusable as problem:
        print(f"check-desktop-image: {problem}", file=sys.stderr)
        return 2
    print(f"check-desktop-image: PASS ({image})")
    return 0


sys.exit(main())
