# `scripts/paparazzi-diff.sh`

Re-renders an app's Paparazzi goldens, ranks the screenshots that differ from the committed baseline by how
many pixels changed, writes montages for review, and restores the goldens. With `--changes <dir>` it also
writes a folder of untouched before/after images and a manifest, so another tool can present them.

The app is found the same way as the other scripts in this folder: the checkout containing the current
directory, or the superproject when run from inside the app's `sage/` submodule. `--repo <dir>` acts on that
checkout instead; in SAGE's own checkout it acts on SAGE.

## Usage

```sh
scripts/paparazzi-diff.sh [--repo <dir>] [--keep] [--no-record] [--top N] [--changes <dir>] [gradle-task]
```

| Option | Meaning |
|---|---|
| `--repo <dir>` | Checkout to review instead of the app around the current directory. |
| `--keep` | Keep the recorded goldens instead of restoring the committed baseline. |
| `--no-record` | Do not run Gradle; rank and collect whatever is already in the working tree. |
| `--top <N>` | Number of montages to write under `build/paparazzi-review/` (default `5`). |
| `--changes <dir>` | Write the changes folder and `manifest.json` under `<dir>`, relative to the caller's directory. Needs `jq`. |
| `<gradle-task>` | Task to run. Defaults to `recordPaparazziDebug`, or to `cleanRecordPaparazziDebug` when `--changes` is given. |

`recordPaparazziDebug` leaves the golden of a deleted test in place. `cleanRecordPaparazziDebug` deletes the
module's goldens before recording, so goldens of tests that no longer exist are reported as removed too;
that is why `--changes` defaults to it when no task is named.

Without `--changes` the script writes and ranks montages under `build/paparazzi-review/`, lists new goldens
under their own heading and removed goldens under theirs, and restores the goldens unless `--keep` is given.
Exit status is `0` on success and `1` when the record task failed, a restore failed, or (with `--changes`) a
committed baseline image could not be resolved or the changes folder was refused. An unresolved committed
image without `--changes` is ranked against its pointer, or skipped when it is empty.

## The changes folder

With `--changes <dir>` the folder is prepared before recording and written as follows:

```
<dir>/
  .gitignore                    (the marker comment, then `*`)
  manifest.json
  before/<golden's repo path>   (changed and removed goldens)
  after/<golden's repo path>    (changed and added goldens)
```

- Before recording, `<dir>` is cleared. If it exists and is not empty, it is accepted only when its
  `manifest.json` has `format: screenshot-changes`, or when the first line of its `.gitignore` is exactly
  `# screenshot-changes: written by paparazzi-diff.sh`. Any other `.gitignore` (such as a bare `*`) is
  refused and left untouched. An empty folder is fine; a previous or unfinished folder from a run that was
  interrupted, failed or left without a manifest is replaced by the next run.
- Right after creating the folder the script writes `<dir>/.gitignore`: the comment line
  `# screenshot-changes: written by paparazzi-diff.sh` followed by `*`. The comment marks the folder as
  this script's even before `manifest.json` exists, and `*` keeps git from seeing its files as new or
  modified goldens.
- Images are byte-for-byte copies: `before` is `HEAD`'s blob after `git lfs smudge`, `after` is the file the
  record task wrote. They are not resized or re-encoded.
- `manifest.json` is written to a temporary file in the folder and moved into place last, so a folder without
  a manifest is never a finished one.
- If writing the folder fails, the script names the file on stderr, leaves no manifest, restores the goldens
  and exits `1`.
- Every difference goes in, whatever `--top` is: changed screenshots have both images, added ones only
  `after` (with `before: null`), removed ones only `before` (with `after: null`).
- A changed screenshot whose pixels differ by at most 2/255 in every channel is rounding noise between
  machines: it is left out of `changes` and counted in `roundingNoise`. A change of image size is a change.
- If a committed image needed for the folder cannot be resolved (its `HEAD` blob is empty or is still an LFS
  pointer after smudging), the script names it on stderr, writes no manifest, restores the goldens and exits
  `1`.
- If the record task fails, the folder is still written with `"incomplete": true`, and the script exits `1`
  as usual. This includes a failure where no golden changed.
- With no differences at all, the folder is still written with an empty `changes` and the script exits `0`.

### Removed goldens

A removed golden is one that exists in `HEAD` and is missing from the working tree after the run. When the
record task **failed**, only goldens that were already missing from the working tree before recording count
as removed: goldens that were present before and are missing afterwards were deleted by the clean task and
never rendered again. Those are left out of `changes` and of `unchanged`, and listed on stderr as not
rendered. They are still restored unless `--keep` is given. With `--keep`, a failed clean recording leaves
the goldens it deleted and did not re-record missing from the working tree; the next run then finds them
already missing before it starts, so if that run also fails they count as removed rather than not rendered.

## Manifest format

```json
{
  "format": "screenshot-changes",
  "version": 1,
  "incomplete": false,
  "unchanged": 431,
  "roundingNoise": 3,
  "changes": [
    {
      "golden": "features/home/screenshot/src/test/snapshots/images/com.example.home_HomeScreenshots_homeLoading[Small_Phone_(Dark)_(Large_Text)_768x1280].png",
      "group": "HomeScreenshots",
      "state": "homeLoading",
      "device": { "name": "Small Phone", "widthPx": 768, "heightPx": 1280 },
      "variant": "Large Text",
      "theme": "dark",
      "before": "before/features/home/screenshot/src/test/snapshots/images/com.example.home_HomeScreenshots_homeLoading[Small_Phone_(Dark)_(Large_Text)_768x1280].png",
      "after": "after/features/home/screenshot/src/test/snapshots/images/com.example.home_HomeScreenshots_homeLoading[Small_Phone_(Dark)_(Large_Text)_768x1280].png"
    }
  ]
}
```

| Field | Type | Meaning |
|---|---|---|
| `format` | string | Always `screenshot-changes`. |
| `version` | number | Format version, currently `1`. An incompatible change raises it. |
| `incomplete` | boolean | `true` when the record task failed, so `changes` may be missing some screenshots. |
| `unchanged` | number | `HEAD`'s goldens that are neither changed, removed, rounding noise nor not rendered. When the task names a module (for example `:features:home:screenshot:recordPaparazziDebug`) and that module's folder exists, only goldens under that folder are counted. |
| `roundingNoise` | number | Changed screenshots left out because every channel differed by at most 2/255. |
| `changes` | array | One object per changed, added or removed golden, sorted by `golden`. |
| `changes[].golden` | string | Repo-relative golden path. |
| `changes[].group` | string | Test class's simple name. |
| `changes[].state` | string | Test method name. A `snapshot(name = "x")` suffix after `]` is kept, so `home` becomes `home_x`; a method ending `Light`/`Dark` loses that ending when it supplied the theme. |
| `changes[].device` | object or null | `{ "name": string, "widthPx": number or null, "heightPx": number or null }`, or `null` when the name does not give one. |
| `changes[].variant` | string or null | Parenthesized label variants (`Large Text`, `Full List`, `Landscape`, `Portrait`) joined with a space in order, or `null`. |
| `changes[].theme` | string or null | `light` or `dark`, from the label's `(Light)`/`(Dark)`, or from a method ending `Light`/`Dark` when the label has none; otherwise `null`. |
| `changes[].before` | string or null | Path to the before image relative to the changes folder, or `null` when there is none. |
| `changes[].after` | string or null | Path to the after image relative to the changes folder, or `null` when there is none. |

Every field is always present; absent values are `null`. Consumers should ignore fields they do not know, so
new optional fields can be added without raising `version`; an incompatible change raises it.

`device.name` and `device.widthPx`/`heightPx` come from the golden's name, which is what the test label
says. The PNG itself is scaled down by Paparazzi, and a landscape variant keeps the portrait width and
height numbers. A label the rules cannot read still gives an entry: its words become the device name and
`widthPx`/`heightPx` are `null`.

## Tests

`/bin/bash scripts/tests/paparazzi-diff-test.sh`, or `scripts/verify.sh shell-test`. It builds throwaway git
repositories with a fake `./gradlew` and stubbed ImageMagick, and uses real ImageMagick for the 2/255 and
3/255 threshold when it is installed.
