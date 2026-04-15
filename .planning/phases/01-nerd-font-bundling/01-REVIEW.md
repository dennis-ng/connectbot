---
phase: 01-nerd-font-bundling
reviewed: 2026-04-15T00:00:00Z
depth: standard
files_reviewed: 8
files_reviewed_list:
  - app/src/main/java/org/connectbot/data/entity/Profile.kt
  - app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt
  - app/src/main/java/org/connectbot/util/TerminalFont.kt
  - app/src/main/java/org/connectbot/util/TerminalFontCompose.kt
  - app/src/main/java/org/connectbot/util/TerminalFontProvider.kt
  - app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt
  - app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt
  - app/src/test/java/org/connectbot/util/TerminalFontTest.kt
findings:
  critical: 0
  warning: 3
  info: 3
  total: 6
status: issues_found
---

# Phase 01: Code Review Report

**Reviewed:** 2026-04-15
**Depth:** standard
**Files Reviewed:** 8
**Status:** issues_found

## Summary

This phase introduces Meslo LGS Nerd Font bundling into ConnectBot. The overall approach is sound: a new `assetPath` field on the `TerminalFont` enum distinguishes bundled assets from Google-Fonts-downloaded entries, and `TerminalFontProvider` adds a dedicated `loadBundledFontSuspend` path. However, two synchronous helper methods on `TerminalFontProvider` were not updated to handle the bundled-asset case, causing them to silently return the fallback typeface instead of loading from assets. One of those methods is called from the Compose font-state machinery, meaning `MESLO_LGS_NF` will never actually render in the terminal unless the call path goes through the suspend functions. There are also minor quality issues: an unused import, a magic-string reference to the enum value, and a silent fallback in `fromName`.

---

## Warnings

### WR-01: `getTypeface(TerminalFont)` ignores `assetPath` and returns fallback for bundled fonts

**File:** `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt:286-292`

**Issue:** `getTypeface()` is the synchronous, "trigger loading and return fallback" helper. It unconditionally delegates to `getTypefaceByName(font.googleFontName, fallback)`. For `MESLO_LGS_NF`, `googleFontName` is `""`, so `getTypefaceByName` returns the fallback immediately (line 267-268) and never triggers asset loading. Any caller that uses `getTypeface(TerminalFont.MESLO_LGS_NF)` will always receive `Typeface.MONOSPACE` and never upgrade to the Nerd Font.

**Fix:**
```kotlin
fun getTypeface(font: TerminalFont, fallback: Typeface = Typeface.MONOSPACE): Typeface {
    if (font == TerminalFont.SYSTEM_DEFAULT) return fallback
    if (font.assetPath != null) {
        val cacheKey = "bundled:${font.assetPath.lowercase()}"
        fontCache[cacheKey]?.let { return it }
        // Trigger background asset load
        scope.launch { loadBundledFontSuspend(font.assetPath) }
        return fallback
    }
    return getTypefaceByName(font.googleFontName, fallback)
}
```

---

### WR-02: `getCachedTypeface(TerminalFont)` returns wrong value for bundled fonts

**File:** `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt:307-312`

**Issue:** `getCachedTypeface()` delegates to `getCachedTypefaceByName(font.googleFontName)`. For `MESLO_LGS_NF`, `googleFontName` is `""`, and `getCachedTypefaceByName("")` returns `Typeface.MONOSPACE` (line 298-300) — not `null`. This makes the function report a false cache hit with the wrong typeface.

In `rememberTerminalFontState` (TerminalFontCompose.kt:59-63), this false hit causes the state to be set to `FontLoadingState.Loaded(Typeface.MONOSPACE)` and the coroutine returns early — the actual asset is never loaded. The Nerd Font will not render when this code path is taken.

**Fix:**
```kotlin
fun getCachedTypeface(font: TerminalFont): Typeface? {
    if (font == TerminalFont.SYSTEM_DEFAULT) return Typeface.MONOSPACE
    if (font.assetPath != null) {
        val cacheKey = "bundled:${font.assetPath.lowercase()}"
        return fontCache[cacheKey]   // null if not yet loaded — correct sentinel
    }
    return getCachedTypefaceByName(font.googleFontName)
}
```

---

### WR-03: `fromName` silently falls back to `SYSTEM_DEFAULT` for unrecognised names

**File:** `app/src/main/java/org/connectbot/util/TerminalFont.kt:54-61`

**Issue:** When a stored font name does not match any enum entry and is not a custom-prefix value, `fromName` returns `SYSTEM_DEFAULT` rather than `null`. The KDoc says "Returns SYSTEM_DEFAULT if not found" but callers that receive `SYSTEM_DEFAULT` have no way to distinguish "the user chose the system default" from "the stored name was invalid". If the database contains a misspelled or stale font name the user's preference is silently discarded; no error is surfaced and the preference cannot be recovered.

`getBundledAssetPath` (line 140-143) calls `fromName` and propagates this: an invalid stored name will return a non-null `SYSTEM_DEFAULT` with a null `assetPath`, so the bundled-asset code path is skipped silently.

**Fix:** Return `null` for not-found (and update callers to treat `null` as "unknown/fallback"):
```kotlin
fun fromName(name: String?): TerminalFont? {
    if (name.isNullOrBlank()) return SYSTEM_DEFAULT
    if (name.startsWith(CUSTOM_PREFIX)) return null
    return entries.find {
        it.name.equals(name, ignoreCase = true) ||
            it.displayName.equals(name, ignoreCase = true)
    }
    // null returned here means "not found" — caller decides fallback
}
```
Update `getBundledAssetPath`, `getDisplayName`, `isBundledFont`, and `isPresetFont` to use `?: SYSTEM_DEFAULT` explicitly so intent is clear.

---

## Info

### IN-01: Magic string `"MESLO_LGS_NF"` in `Profile.createDefault()`

**File:** `app/src/main/java/org/connectbot/data/entity/Profile.kt:91`

**Issue:** The `fontFamily` value is hard-coded as the string `"MESLO_LGS_NF"` rather than referencing `TerminalFont.MESLO_LGS_NF.name`. If the enum entry is ever renamed, this string will silently mismatch and the default profile will fall back to the system font with no compile-time warning.

**Fix:**
```kotlin
fun createDefault(): Profile = Profile(
    id = 0,
    name = "Default",
    fontFamily = TerminalFont.MESLO_LGS_NF.name
)
```
This requires adding the `TerminalFont` import to `Profile.kt`, but makes the coupling explicit and refactor-safe.

---

### IN-02: Unused import `android.util.Log` in `TerminalFontProvider`

**File:** `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt:22`

**Issue:** `android.util.Log` is imported and a `TAG` constant is declared (line 364), but no `Log.*` call exists anywhere in the file — all logging goes through `Timber` as required by project conventions. The `TAG` constant is also dead code.

**Fix:** Remove the import and the `TAG` constant:
```kotlin
// Remove line 22: import android.util.Log
// Remove line 364: private const val TAG = "TerminalFontProvider"
```

---

### IN-03: Test `all existing entries have null assetPath` will break when future bundled fonts are added

**File:** `app/src/test/java/org/connectbot/util/TerminalFontTest.kt:86-91`

**Issue:** The test asserts that every enum entry except `MESLO_LGS_NF` has a null `assetPath`. This is a brittle snapshot assertion: adding a second bundled font to `TerminalFont` will fail this test, causing unnecessary friction and potentially masking the intent of the assertion. The test name suggests it is meant to document which fonts are bundled, not to prevent future bundled fonts.

**Fix:** Reframe the assertion to express the actual invariant — that `MESLO_LGS_NF` is bundled — rather than that all others are not:
```kotlin
@Test
fun `MESLO_LGS_NF is the only bundled font`() {
    val bundled = TerminalFont.entries.filter { it.assetPath != null }
    assertThat(bundled).containsExactly(TerminalFont.MESLO_LGS_NF)
}
```
This keeps the same safety net while being honest about what it guards. If a second bundled font is intentionally added, the test fails with a clear message rather than silently accepting partial additions.

---

_Reviewed: 2026-04-15_
_Reviewer: Claude (gsd-code-reviewer)_
_Depth: standard_
