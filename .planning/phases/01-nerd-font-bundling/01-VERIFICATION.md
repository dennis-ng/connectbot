---
phase: 01-nerd-font-bundling
verified: 2026-04-15T08:00:00Z
status: human_needed
score: 8/9 must-haves verified
overrides_applied: 0
human_verification:
  - test: "Open a terminal session to an SSH host running Powerlevel10k. With MesloLGS NF as the active font (new default profile), verify that prompt icons — git branch symbols, folder glyphs, status indicators — render as single-width characters and are not double-width or broken boxes."
    expected: "Nerd Font glyphs display at correct single-cell width. The prompt layout does not shift or overlap due to wide/double-width glyph misclassification."
    why_human: "FONT-04 / Roadmap SC-3: Correct single-cell glyph width depends on the font's built-in advance metrics and termlib's rendering engine. No app-layer width-override code was added in this phase; correctness can only be confirmed by visual inspection in a live terminal session with Powerlevel10k active."
---

# Phase 1: Nerd Font Bundling Verification Report

**Phase Goal:** Nerd Font glyphs render correctly out of the box for new and existing users
**Verified:** 2026-04-15T08:00:00Z
**Status:** human_needed
**Re-verification:** No — initial verification

## Goal Achievement

### Observable Truths

| # | Truth | Status | Evidence |
|---|-------|--------|----------|
| 1 | MesloLGS NF Regular TTF is bundled as an APK asset | VERIFIED | `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf` exists, 2.6MB |
| 2 | TerminalFont enum includes MESLO_LGS_NF with assetPath property | VERIFIED | `TerminalFont.kt` line 29: `MESLO_LGS_NF("MesloLGS Nerd Font", "", "fonts/MesloLGS-NF-Regular.ttf")` |
| 3 | TerminalFontProvider loads bundled fonts from assets with caching | VERIFIED | `TerminalFontProvider.kt` lines 136-152: `loadBundledFontSuspend()` with `"bundled:"` prefix cache key and `Typeface.createFromAsset()` |
| 4 | TerminalFontCompose routes MESLO_LGS_NF to asset loading, not Google Fonts | VERIFIED | `TerminalFontCompose.kt` lines 160-179: `isBundledFont()` check precedes `getGoogleFontName()` path |
| 5 | New profiles default to MesloLGS NF font without user intervention | VERIFIED | `Profile.kt` line 91: `fontFamily = "MESLO_LGS_NF"` in `createDefault()` |
| 6 | Existing profiles with fontFamily=null continue using system Monospace | VERIFIED | `Profile.kt` line 64: data class `fontFamily: String? = null` unchanged; `createDefault()` is the only setter |
| 7 | MesloLGS NF appears first in font picker on both oss and google flavors | VERIFIED | `ProfileEditorScreen.kt` lines 297-318: `bundledOptions` (assetPath != null) placed before `systemDefaultOption` and `downloadableOptions`; `downloadableOptions` gated by `HAS_DOWNLOADABLE_FONTS` |
| 8 | Bundled fonts always appear in picker regardless of HAS_DOWNLOADABLE_FONTS flag | VERIFIED | `ProfileEditorScreen.kt` lines 297-302: `bundledOptions` computed unconditionally before the `if (BuildConfig.HAS_DOWNLOADABLE_FONTS)` branch |
| 9 | Nerd Font glyphs render at correct single-cell width using font built-in metrics | NEEDS HUMAN | No app-layer glyph width override exists; correctness requires visual confirmation in a live terminal with Powerlevel10k |

**Score:** 8/9 truths verified (truth 9 needs human)

### Required Artifacts

| Artifact | Expected | Status | Details |
|----------|----------|--------|---------|
| `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf` | Bundled Nerd Font asset | VERIFIED | 2,594,368 bytes — exceeds 1MB threshold |
| `app/src/main/java/org/connectbot/util/TerminalFont.kt` | MESLO_LGS_NF enum entry with assetPath | VERIFIED | Contains `MESLO_LGS_NF`, `val assetPath: String? = null`, `isBundledFont()`, `getBundledAssetPath()` |
| `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt` | Asset-based font loading with cache | VERIFIED | Contains `createFromAsset`, `"bundled:"` cache prefix, bundled-first routing in all load methods |
| `app/src/main/java/org/connectbot/util/TerminalFontCompose.kt` | Bundled font branch before Google Fonts path | VERIFIED | `isBundledFont(storedValue)` check at line 161 precedes `getGoogleFontName()` at line 182 |
| `app/src/main/java/org/connectbot/data/entity/Profile.kt` | Default profile with fontFamily = MESLO_LGS_NF | VERIFIED | `createDefault()` sets `fontFamily = "MESLO_LGS_NF"` |
| `app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt` | Font picker with bundled fonts first | VERIFIED | Three-tier ordering: `bundledOptions + systemDefaultOption + downloadableOptions` |
| `app/src/test/java/org/connectbot/util/TerminalFontTest.kt` | Unit tests for TerminalFont enum with MESLO_LGS_NF | VERIFIED | 14 `@Test` methods covering all required behaviors |
| `app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt` | Robolectric tests for asset font loading | VERIFIED | 6 `@Test` methods, `@RunWith(RobolectricTestRunner::class)` |
| `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` | Unit tests for default profile font | VERIFIED | 4 `@Test` methods including MESLO_LGS_NF default and null-preservation |

### Key Link Verification

| From | To | Via | Status | Details |
|------|----|-----|--------|---------|
| `TerminalFontCompose.kt` | `TerminalFont.kt` | `TerminalFont.isBundledFont(storedValue)` before Google Fonts path | WIRED | Line 161 check fires before `getGoogleFontName()` at line 182 |
| `TerminalFontProvider.kt` | `assets/fonts/MesloLGS-NF-Regular.ttf` | `Typeface.createFromAsset(context.assets, assetPath)` | WIRED | Line 144 in `loadBundledFontSuspend()` |
| `Profile.kt` | `TerminalFont.kt` | `fontFamily = "MESLO_LGS_NF"` string matches `TerminalFont.MESLO_LGS_NF.name` | WIRED | `createDefault()` line 91; `fromName("MESLO_LGS_NF")` resolves correctly |
| `ProfileEditorScreen.kt` | `TerminalFont.kt` | `TerminalFont.entries.filter { it.assetPath != null }` | WIRED | Lines 297-302 filter correctly separates bundled from downloadable fonts |
| `ConsoleScreen.kt` | `TerminalFontCompose.kt` | `rememberTerminalTypefaceResultFromStoredValue(bridge.fontFamily)` | WIRED | Line 481; result `typeface` passed to `Terminal(typeface = fontResult.typeface)` at line 504 |
| `TerminalBridge.kt` | `Profile.kt` | `fontFamily = profile.fontFamily` | WIRED | Line 213 assigns profile font to bridge for consumption by ConsoleScreen |

### Data-Flow Trace (Level 4)

| Artifact | Data Variable | Source | Produces Real Data | Status |
|----------|--------------|--------|-------------------|--------|
| `ConsoleScreen.kt` Terminal composable | `fontResult.typeface` | `rememberTerminalTypefaceResultFromStoredValue(bridge.fontFamily)` → `Typeface.createFromAsset()` | Yes — font file loaded from APK assets via `TerminalFontCompose.kt` | FLOWING |
| `ProfileEditorScreen.kt` FontFamilySelector | `bundledOptions` | `TerminalFont.entries.filter { it.assetPath != null }` — real enum entries, not hardcoded | Yes — driven by live enum data with `assetPath` field | FLOWING |

### Behavioral Spot-Checks

Step 7b: SKIPPED — Android/Kotlin project; no node-runnable entry points. Tests require Gradle + JDK 17 environment.

### Requirements Coverage

| Requirement | Source Plan | Description | Status | Evidence |
|-------------|------------|-------------|--------|----------|
| FONT-01 | 01-01 | App bundles MesloLGS NF TTF as APK asset | SATISFIED | `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf` exists (2.6MB) |
| FONT-02 | 01-02 | MesloLGS NF is default for newly created host profiles | SATISFIED | `Profile.createDefault()` sets `fontFamily = "MESLO_LGS_NF"` |
| FONT-03 | 01-02 | MesloLGS NF appears in font picker alongside existing fonts | SATISFIED | `bundledOptions` in `FontFamilySelector` always includes MESLO_LGS_NF first |
| FONT-04 | 01-01 | Terminal renders Nerd Font glyphs with proper single-cell width | NEEDS HUMAN | Asset loaded and passed to `Terminal(typeface=...)` correctly; visual rendering needs live confirmation |

### Anti-Patterns Found

No anti-patterns detected across the 9 modified/created files. No TODO/FIXME comments, no stub returns, no hardcoded empty collections reaching user-visible UI.

### Human Verification Required

#### 1. Nerd Font Glyph Rendering at Single-Cell Width (FONT-04, Roadmap SC-3)

**Test:** Connect to an SSH host running Zsh with Powerlevel10k configured. The terminal session should use the default new profile (MesloLGS NF). Observe the rendered prompt.

**Expected:** Git branch symbols (e.g., ), directory glyphs, and Powerlevel10k segment icons render at correct single-cell width. The prompt does not have layout artifacts (double-width blank columns, overlapping text, misaligned separators). Glyphs look visually identical to rendering MesloLGS NF in a desktop terminal like iTerm2 or Kitty.

**Why human:** The `Terminal` composable from `org.connectbot.terminal` (termlib) receives the MesloLGS NF `Typeface` object at `typeface = fontResult.typeface`. Whether the font's advance metrics cause each Nerd Font glyph to occupy exactly one terminal column can only be confirmed visually. No app-layer `singleCell`/`cellWidth` override code was added in this phase — the implementation relies entirely on the font's built-in metrics and termlib's character width classification.

### Gaps Summary

No gaps blocking goal achievement. All infrastructure for Nerd Font bundling is verified: asset present, enum extended, provider routes correctly, Compose branch wired, default profile set, font picker ordering correct, and the full data-flow from `Profile.fontFamily` → `TerminalBridge.fontFamily` → `rememberTerminalTypefaceResultFromStoredValue` → `Terminal(typeface=...)` is confirmed.

The single human verification item is FONT-04's glyph rendering quality — the code correctly delivers the MesloLGS NF typeface to the terminal renderer, but visual confirmation of single-cell glyph width requires a live device test.

---

_Verified: 2026-04-15T08:00:00Z_
_Verifier: Claude (gsd-verifier)_
