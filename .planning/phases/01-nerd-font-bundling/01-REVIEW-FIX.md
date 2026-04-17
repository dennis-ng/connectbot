---
phase: 01-nerd-font-bundling
fixed_at: 2026-04-15T00:00:00Z
review_path: .planning/phases/01-nerd-font-bundling/01-REVIEW.md
iteration: 1
findings_in_scope: 3
fixed: 3
skipped: 0
status: all_fixed
---

# Phase 01: Code Review Fix Report

**Fixed at:** 2026-04-15
**Source review:** .planning/phases/01-nerd-font-bundling/01-REVIEW.md
**Iteration:** 1

**Summary:**
- Findings in scope: 3
- Fixed: 3
- Skipped: 0

## Fixed Issues

### WR-01: `getTypeface(TerminalFont)` ignores `assetPath` and returns fallback for bundled fonts

**Files modified:** `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt`
**Commit:** 305025f0
**Applied fix:** Added an `assetPath` check before delegating to `getTypefaceByName`. When the font has a non-null `assetPath`, the method now checks the cache using the `bundled:` key prefix, returns the cached typeface if present, otherwise launches a background coroutine to load from assets and returns the fallback in the meantime.

### WR-02: `getCachedTypeface(TerminalFont)` returns wrong value for bundled fonts

**Files modified:** `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt`
**Commit:** 305025f0
**Applied fix:** Added an `assetPath` check before delegating to `getCachedTypefaceByName`. When the font has a non-null `assetPath`, the method now looks up the cache using the `bundled:` key prefix and returns `null` (not a false-hit `Typeface.MONOSPACE`) when the font has not been loaded yet. This allows `rememberTerminalFontState` to correctly detect that the bundled font needs loading.

### WR-03: `fromName` silently falls back to `SYSTEM_DEFAULT` for unrecognised names

**Files modified:** `app/src/main/java/org/connectbot/util/TerminalFont.kt`
**Commit:** 06085d4f
**Applied fix:** Removed the `?: SYSTEM_DEFAULT` fallback from the `entries.find` call so that `fromName` returns `null` when no matching entry is found. Updated KDoc to document the new contract. All existing callers already use safe-navigation (`?.`) with appropriate defaults, so no caller changes were needed.

---

_Fixed: 2026-04-15_
_Fixer: Claude (gsd-code-fixer)_
_Iteration: 1_
