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
LINKAGE_NAME = re.compile(r"[\w.$]*" + LINKAGE_ERROR.pattern)


# Fewer pixels than this never count, or a caret would fail a small window: it takes 24, a short line of text over 1,000.
FEW_PIXELS = 50
STOP_SIGNALS = (signal.SIGTERM, signal.SIGINT, signal.SIGHUP)


class Failure(Exception):
    """The app failed the check."""


class Unusable(Exception):
    """The check could not be made."""


def app_image(path):
    """The image at `path`, or the only one directly inside it."""
    def is_image(folder):
        return os.path.isdir(os.path.join(folder, "bin")) and os.path.isdir(os.path.join(folder, "lib", "app"))

    found = [path] if is_image(path) else sorted(filter(is_image, glob.glob(os.path.join(glob.escape(path), "*"))))
    if not found:
        raise Unusable(f"no app image (a folder with bin/ and lib/app/) at {path}")
    if len(found) > 1:
        raise Unusable(f"several app images in {path}: {', '.join(map(os.path.basename, found))}; name one of them")
    return os.path.abspath(found[0])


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


# --- What has to be cleaned up -----------------------------------------------------------------------------------

processes, folders = [], []


class Signals:
    """
    The first stop signal ends the check through SystemExit, so that everything is cleaned up; later ones are ignored.
    Inside `with signals:` it waits for the end of the block, so that nothing is started without being listed above.
    """
    held, stopping, waiting = 0, False, None

    def catch(self):
        for number in STOP_SIGNALS:
            signal.signal(number, self.on_signal)

    def on_signal(self, number, _):
        if self.stopping:
            return
        self.stopping = True
        if self.held:
            self.waiting = number
        else:
            sys.exit(128 + number)

    def __enter__(self):
        self.held += 1

    def __exit__(self, *_):
        self.held -= 1
        if self.waiting and not self.held:
            number, self.waiting = self.waiting, None
            sys.exit(128 + number)


signals = Signals()


def start(command, **options):
    """Starts a process in a session of its own, so that everything it starts can be stopped with it."""
    with signals:
        process = subprocess.Popen(command, start_new_session=True, **options)
        processes.append(process)
    return process


def stop(process):
    """Stops a process from start(), with everything it started."""
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(process.pid, sig)
        except (ProcessLookupError, PermissionError):
            pass
        try:
            process.wait(10)
            break
        except subprocess.TimeoutExpired:
            continue
    # A child may outlive a launcher that has already ended.
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass


def clean_up():
    with signals:
        while processes:
            stop(processes[-1])
            processes.pop()
        while folders:
            shutil.rmtree(folders.pop(), ignore_errors=True)


def run_java(program, arguments, what, seconds, env=None):
    """Runs one of the Java programs beside this file; returns its exit code and output."""
    process = start([java(), os.path.join(HERE, program)] + arguments, env=env, stdin=subprocess.DEVNULL,
                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
    try:
        output = process.communicate(timeout=seconds)[0]
    except subprocess.TimeoutExpired:
        raise Unusable(f"{what} took longer than {seconds:g} seconds")
    with signals:
        processes.remove(process)
    return process.returncode, output


def same_in_every_run(text):
    """`text` without what differs between two healthy runs: object ids, and the hash Compose adds to a jar's name."""
    return re.sub(r"-[0-9a-f]{20,}(?=\.jar)", "", re.sub(r"@(0x)?[0-9a-f]+", "@", text))


# --- Linking -----------------------------------------------------------------------------------------------------


def link(image, options, prefix):
    """Links every class of `image`; returns {class: (error, the class it misses or "")} and the names of all classes."""
    report, classes = (os.path.join(options.out, prefix + name) for name in ("links.txt", "classes.txt"))
    code, output = run_java("LinkClasses.java", [os.path.join(image, "lib", "app"), classes], "linking the classes",
                            options.tool_timeout)
    with open(report, "w") as f:
        f.write(output)
    if code != 0:
        raise Unusable(f"the classes could not be linked, see {report}: {output.strip()[-300:]}")
    rows = (line.split("\t") for line in output.splitlines() if line.count("\t") == 2)
    with open(classes) as f:
        return {name: (error, missing) for name, error, missing in rows}, set(f.read().split("\n"))


def check_links(image, baseline, options):
    broken, _ = link(image, options, "")
    before, present = link(baseline, options, "baseline-") if baseline else ({}, set())

    def excused(name):
        error, missing = broken[name]
        if not baseline:
            return bool(missing)
        # An optional class is one that the unshrunk app lacks too. Any other error must be the very same.
        before_error, before_missing = before.get(name, ("", ""))
        return bool(before_missing) and missing not in present if missing else \
            same_in_every_run(error) == same_in_every_run(before_error)

    failed = sorted(name for name in broken if not excused(name))
    if failed:
        lines = [f"  {name}: {broken[name][0]} {broken[name][1]}".rstrip() for name in failed]
        more = [f"  and {len(lines) - 10} more"] if len(lines) > 10 else []
        raise Failure("\n".join([f"{len(failed)} classes do not link:"] + lines[:10] + more))
    print(f"links: ok ({len(broken)} classes miss optional ones)", flush=True)


# --- The display -------------------------------------------------------------------------------------------------


class Display:
    """A private Xvfb whose frame buffer is a file, so nothing else is needed to see what was drawn."""

    def __init__(self, work, log_path):
        frames = os.path.join(work, "frames")
        os.mkdir(frames)
        # No cursor: moving it would look like a change on the screen.
        reader, writer = os.pipe()
        with open(log_path, "wb") as log:
            self.server = start(
                ["Xvfb", "-displayfd", str(writer), "-screen", "0", f"{WIDTH}x{HEIGHT}x24", "-fbdir", frames,
                 "-nocursor", "-nolisten", "tcp"],
                pass_fds=[writer], stdout=log, stderr=log)
        os.close(writer)
        try:
            # Xvfb writes the number and the newline separately, and ends if the pipe is closed before the second.
            number, deadline = b"", time.monotonic() + 20
            while not number.endswith(b"\n"):
                ready = select.select([reader], [], [], max(0, deadline - time.monotonic()))[0]
                part = os.read(reader, 16) if ready else b""
                if not part:
                    raise Unusable(f"Xvfb did not start, see {log_path}")
                number += part
            self.name = ":" + number.decode().strip()
            with open(os.path.join(frames, "Xvfb_screen0"), "rb") as f:
                self.buffer = mmap.mmap(f.fileno(), 0, prot=mmap.PROT_READ)
        finally:
            os.close(reader)
        # An XWD file: its header size, bytes per line and colour map size, then the pixels as blue, green, red, unused.
        header = struct.unpack(">25I", self.buffer[:100])
        self.offset, self.stride = header[0] + header[19] * 12, header[12]
        self.blank = self.rows()

    def screen(self):
        return Screen(self.rows(), self.blank)

    def rows(self):
        return [self.buffer[start:start + WIDTH * 4]
                       for start in range(self.offset, self.offset + HEIGHT * self.stride, self.stride)]


def bounds(boxes):
    """The box (left, top, right, bottom) around `boxes`, or None without any."""
    boxes = [box for box in boxes if box]
    return tuple(pick(box[side] for box in boxes) for side, pick in enumerate((min, min, max, max))) if boxes else None


class Screen:
    def __init__(self, rows, blank):
        self.rows, self.blank = rows, blank

    def colours(self):
        return len({row[x:x + 3] for row in self.rows[::4] for x in range(0, WIDTH * 4, 16)})

    def window(self):
        """The box around everything the app drew: a virtual display has nothing else on it."""
        def drawn(row, blank, columns):
            return next((x for x in columns if row[x * 4:x * 4 + 3] != blank[x * 4:x * 4 + 3]), None)

        boxes = []
        for y, (row, blank) in enumerate(zip(self.rows, self.blank)):
            left = drawn(row, blank, range(WIDTH)) if row != blank else None
            if left is not None:
                boxes.append((left, y, drawn(row, blank, reversed(range(WIDTH))) + 1, y + 1))
        return bounds(boxes)

    def difference(self, other):
        """The pixels (x, y) that clearly differ."""
        return [(x, y) for y, (a, b) in enumerate(zip(self.rows, other.rows)) if a != b for x in range(WIDTH)
                if any(abs(p - q) > 16 for p, q in zip(a[x * 4:x * 4 + 3], b[x * 4:x * 4 + 3]))]

    def marked(self, pixels):
        """This screen, dark, with `pixels` in red."""
        darker = bytes(value // 4 for value in range(256))
        rows = [bytearray(row.translate(darker)) for row in self.rows]
        for x, y in pixels:
            rows[y][x * 4:x * 4 + 3] = b"\0\0\xff"
        return Screen(rows, self.blank)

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


def run(image, options, prefix, known=None):
    """
    Starts the app of `image`, checks its window and log, and returns its last screen and the linkage errors it logged.
    With `known`, only errors not in it count; without, they all do. The unshrunk app's never do.
    """
    log_path = os.path.join(options.out, prefix + "app.log")
    with signals:
        work = tempfile.mkdtemp(prefix="desktop-image-")
        folders.append(work)
    try:
        display = Display(work, os.path.join(options.out, prefix + "display.log"))
        log_file = AppLog(log_path, {work: "{work}", image: "{image}"}, known, fails=not prefix)
        env = environment(work, display.name, options)
        started = time.monotonic()
        with open(log_path, "wb") as log:
            app = start([launcher(image)] + options.arg, env=env, cwd=env["HOME"], stdin=subprocess.DEVNULL, stdout=log,
                        stderr=log)

        def show(name):
            """Lets the app run on for a while, then checks and saves what it shows."""
            deadline = time.monotonic() + options.settle
            while time.monotonic() < deadline and app.poll() is None:
                time.sleep(0.1)
            screen = display.screen()
            screen.save(os.path.join(options.out, prefix + name))
            log_file.check()
            if app.poll() is not None:
                raise Failure(f"the app ended by itself with exit code {app.returncode}, see {log_path}")
            if screen.colours() < CONTENT_COLOURS:
                raise Failure(f"the window went blank, see {prefix}{name}")
            return screen

        while display.screen().colours() < CONTENT_COLOURS:
            if app.poll() is not None or time.monotonic() - started > options.timeout:
                display.screen().save(os.path.join(options.out, prefix + "window.png"))
                log_file.check()
                if app.poll() is not None:
                    server = display.server.poll()
                    also = "" if server is None else f"; Xvfb had ended too, with exit code {server}"
                    raise Failure(f"the app ended before it drew anything, with exit code {app.returncode}, see {log_path}"
                                  + also)
                raise Failure(f"no window with content after {options.timeout:g} seconds, see {log_path}")
            time.sleep(0.05)
        print(f"{prefix}window: content after {time.monotonic() - started:.1f} s", flush=True)
        screen = show("window.png")
        if options.input:
            before = screen
            drive(options, env, log_file)
            screen = show("after-input.png")
            if not screen.difference(before):
                raise Failure("the --input steps changed nothing on the screen")
        return screen, log_file.errors()
    finally:
        clean_up()


def drive(options, env, log_file):
    waits = sum(map(float, re.findall(r"(?:^|;)\s*wait\s+(\d+(?:\.\d+)?)", options.input)))
    code, output = run_java("DriveInput.java", [options.input], "the --input steps", options.tool_timeout + waits,
                            {k: v for k, v in env.items() if k != "JAVA_TOOL_OPTIONS"})
    if code != 0:
        log_file.check()
        raise Unusable(f"the --input steps failed: {output.strip()[-500:]}")


class AppLog:
    def __init__(self, path, places, known, fails):
        self.path, self.places, self.known, self.fails = path, places, known or set(), fails
        self.noted = set()

    def errors(self):
        """
        {what identifies an error: its line}, for every linkage error. That is the exception with its message, which
        names the class. Without a message it is the whole line, apart from times and numbers, and where it happened.
        """
        with open(self.path, errors="replace") as log:
            lines = log.read()
        for place, name in self.places.items():
            lines = lines.replace(place, name)
        lines = [line.strip() for line in lines.splitlines()]
        found = {}
        for number, line in enumerate(lines):
            match = LINKAGE_ERROR.search(line)
            if not match:
                continue
            what, following = line[match.start():], lines[number + 1:number + 5]
            if not line.startswith(":", match.end()):
                what = re.sub(r"\d+:\d+:\d+([.,]\d+)?|(?<![\w.$])\d+(?![\w$])", "#", line)
                what += " " + next((text for text in following[:1] if text.startswith("at ")), "")
            elif match.group(1) == "VerifyError" and "Location:" in following[:3]:
                what += " " + following[following.index("Location:") + 1]
            found.setdefault(same_in_every_run(what), line)
        return found

    def check(self):
        if not self.fails:
            return
        errors = self.errors()
        for what, line in errors.items():
            if what in self.known and what not in self.noted:
                self.noted.add(what)
                print(f"note: the unshrunk app logs this too: {line[LINKAGE_NAME.search(line).start():][:300]}", flush=True)
        new = [line for what, line in errors.items() if what not in self.known]
        if new:
            raise Failure("\n".join([f"linkage errors in {self.path}:"] + ["  " + line[:300] for line in new[:5]]))


def compare(screen, expected, options):
    pixels = screen.difference(expected)
    left, top, right, bottom = bounds([screen.window(), expected.window()])
    share = 100 * len(pixels) / ((right - left) * (bottom - top))
    summary = f"{len(pixels)} pixels, {share:.3f}% of the window, differ from the baseline"
    if pixels:
        x, y, x_end, y_end = bounds([(x, y, x + 1, y + 1) for x, y in pixels])
        summary += f", all within {x_end - x}x{y_end - y} at {x},{y}"
        screen.marked(pixels).save(os.path.join(options.out, "difference.png"))
    print(f"screens: {summary}", flush=True)
    if share > options.tolerance and (len(pixels) > FEW_PIXELS or options.tolerance == 0):
        raise Failure(f"the last screen differs from the baseline's by {share:.3f}% of the window, more than "
                      f"{options.tolerance:g}%: see difference.png in {options.out}")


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
    parser.add_argument("--tolerance", type=float, default=0.01)
    parser.add_argument("--tool-timeout", type=float, default=300)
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
    signals.catch()
    try:
        check(options)
    except Failure as failure:
        print(f"check-desktop-image: FAIL\n{failure}", file=sys.stderr)
        return 1
    except Unusable as problem:
        print(f"check-desktop-image: {problem}", file=sys.stderr)
        return 2
    finally:
        # Again, for a signal that came just before run() could do it.
        clean_up()
    print(f"check-desktop-image: PASS ({options.image})")
    return 0


def check(options):
    options.image = image = app_image(options.image)
    baseline = app_image(options.baseline) if options.baseline else None
    os.makedirs(options.out, exist_ok=True)
    for name in ("links.txt", "classes.txt", "app.log", "display.log", "window.png", "after-input.png", "difference.png"):
        for prefix in ("", "baseline-"):
            if os.path.exists(os.path.join(options.out, prefix + name)):
                os.remove(os.path.join(options.out, prefix + name))
    expected = known = None
    if baseline:
        try:
            expected, known = run(baseline, options, "baseline-")
        except Failure as failure:
            raise Failure(f"the unshrunk app failed too, so this says nothing about shrinking: {failure}")

    def check_app():
        screen, _ = run(image, options, "", known)
        if expected:
            compare(screen, expected, options)

    # A class that doesn't link and what the app then does are both worth knowing.
    failures, problems = [], []
    for part in (lambda: check_links(image, baseline, options), check_app):
        try:
            part()
        except Failure as failure:
            failures.append(str(failure))
        except Unusable as problem:
            problems.append(str(problem))
    if failures:
        raise Failure("\n".join(failures + problems))
    if problems:
        raise Unusable("\n".join(problems))


if __name__ == "__main__":
    sys.exit(main())
