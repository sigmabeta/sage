# `:common:ui:library-composables:screenshot`

> Paparazzi goldens of the shared library screens, for an imaginary app that keeps books.

A test leaf: nothing may depend on it. It covers the folder picker, Manage Library, the scan status screen, the scan
card's three looks, long names and page-shaped entries, and the prompt for file access, on every device of
`ScreenshotDevices.matrix`, in light and dark. The card with long names is also on a phone at 200% font size.

```
./gradlew :common:ui:library-composables:screenshot:verifyPaparazziDebug
./gradlew :common:ui:library-composables:screenshot:recordPaparazziDebug
```

Record only for an intended change to a screen. The goldens are in Git LFS: run `git lfs pull` first, or every
comparison fails.

## Module facts

- **Plugin:** `sage.screenshot`
- **Targets:** Android only (Paparazzi)
- **SAGE/module dependencies:** `:common:ui:library-composables`, `:testing:screenshot-harness`
