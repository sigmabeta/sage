# `:common:ui:composables:screenshot`

> Paparazzi goldens of shared rows, for an imaginary app that keeps documents.

A test leaf: nothing may depend on it. It covers the page-shaped image row (`RowImageShape.PAGE`) in its normal,
active, placeholder, failed, focused, loading and large-text states, and the captions of the checkbox row. Each is
drawn in light and dark on a phone and on a tablet, which are either side of the 600 dp where a page row grows.

```
./gradlew :common:ui:composables:screenshot:verifyPaparazziDebug
./gradlew :common:ui:composables:screenshot:recordPaparazziDebug
```

Record only for an intended change to a row. The goldens are in Git LFS: run `git lfs pull` first, or every
comparison fails. Paparazzi draws the tint of an active page's shadow; a real device does so from API 28.

## Module facts

- **Plugin:** `sage.screenshot`
- **Targets:** Android only (Paparazzi)
- **SAGE/module dependencies:** `:common:ui:composables`, `:testing:screenshot-harness`
