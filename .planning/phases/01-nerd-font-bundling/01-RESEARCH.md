# Phase 01: Nerd Font Bundling - Research

**Researched:** 2026-04-15
**Domain:** Android font bundling, Nerd Font glyph rendering, terminal typeface integration
**Confidence:** HIGH

## Summary

This phase bundles the MesloLGS NF Regular TTF as an APK asset and integrates it into ConnectBot's existing font system. The codebase already has a well-structured `TerminalFont` enum, a `TerminalFontProvider` for async loading with caching, and a `LocalFontProvider` for file-based fonts. The font picker in `ProfileEditorScreen` builds its list from `TerminalFont.entries` plus custom/local fonts. The Console screen loads the selected font via `rememberTerminalTypefaceResultFromStoredValue()` and passes the `Typeface` to the `Terminal` composable.

The primary integration path is: add a new `MESLO_LGS_NF` enum entry to `TerminalFont`, add an asset-loading branch in `TerminalFontProvider` (using `Typeface.createFromAsset()`), update `Profile.createDefault()` to set the new default, and adjust the font picker ordering to show MesloLGS NF first. This is a low-risk change because the existing font system already handles multiple loading strategies (Google Fonts API, local files) -- adding an asset-based path follows the same patterns.

**Primary recommendation:** Add `MESLO_LGS_NF` to the `TerminalFont` enum with an empty `googleFontName` (it is not a Google Font), add asset-loading logic in `TerminalFontProvider`, and place the TTF at `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf`.

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
- **D-01:** Bundle MesloLGS NF Regular weight TTF as an APK asset in `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf`
- **D-02:** Load via `Typeface.createFromAsset()` -- works on both `oss` and `google` build flavors without Google Play Services dependency
- **D-03:** Regular weight only -- Bold/Italic deferred to v2 (FONT-V2-03)
- **D-04:** Add `MESLO_LGS_NF` as a new entry in the `TerminalFont` enum, same tier as JetBrains Mono, Source Code Pro, etc.
- **D-05:** Special-case loading for this entry: use `Typeface.createFromAsset()` instead of the Google Fonts API path since the font is bundled, not downloaded
- **D-06:** Show MesloLGS NF at the top of the font picker list, then remaining fonts alphabetically
- **D-07:** New profiles default to MesloLGS NF (`Profile.createDefault()` sets `fontFamily = "MESLO_LGS_NF"`)
- **D-08:** Existing profiles are untouched -- no Room migration needed. `fontFamily = null` continues to mean system Monospace

### Claude's Discretion
- Glyph width handling: whether to trust the font's built-in metrics for single-cell width or add explicit width override logic in the rendering layer -- decide during planning based on testing

### Deferred Ideas (OUT OF SCOPE)
None -- discussion stayed within phase scope
</user_constraints>

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| FONT-01 | App bundles MesloLGS NF (Mono variant) Regular weight TTF as an APK asset | D-01: Place TTF in `app/src/main/assets/fonts/`. MesloLGS NF from Powerlevel10k already has single-cell-width Nerd Font glyphs (it is the "S" small-line-gap variant with custom NF patching). |
| FONT-02 | MesloLGS NF is set as the default font for newly created host profiles | D-07: Update `Profile.createDefault()` to set `fontFamily = "MESLO_LGS_NF"`. D-08 confirms no migration needed for existing profiles. |
| FONT-03 | MesloLGS NF appears as a selectable option in the font picker alongside existing fonts | D-04/D-06: Add enum entry, modify `FontFamilySelector` in `ProfileEditorScreen` to show it at top. Must appear in both `oss` and `google` flavors. |
| FONT-04 | Terminal renders Nerd Font glyphs (Powerlevel10k icons) correctly with proper single-cell width | MesloLGS NF already constrains Nerd Font glyphs to single-cell width. `TerminalBridge.setFontSize()` measures `charWidth` from `Paint.getTextWidths("X")` which gives the monospace cell width; NF glyphs in MesloLGS NF are patched to fit within this cell. Discretion area: verify at runtime that no explicit width clamping is needed. |
</phase_requirements>

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| Font asset bundling | APK Build / Static Asset | -- | TTF file is a static asset included at build time |
| Font loading (Typeface creation) | Android Framework (Typeface API) | Service layer (TerminalBridge) | `Typeface.createFromAsset()` is an Android SDK call; the Typeface is consumed by TerminalBridge's Paint |
| Font picker UI | Frontend (Compose UI) | -- | `FontFamilySelector` composable in ProfileEditorScreen |
| Default profile configuration | Data Layer | -- | `Profile.createDefault()` in the entity class sets the default font |
| Glyph rendering at proper width | Service layer (TerminalBridge) | -- | `TerminalBridge.setFontSize()` measures cell width from Paint metrics; glyph rendering happens through the terminal canvas |

## Standard Stack

### Core

No new libraries are needed. This phase uses only existing Android SDK APIs and project infrastructure.

| Library/API | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `android.graphics.Typeface` | Android SDK (minSdk 24+) | Load bundled TTF from assets | `createFromAsset()` is the standard Android API for bundled fonts; available since API 1 [VERIFIED: Android developer docs] |
| MesloLGS NF Regular TTF | From Powerlevel10k (romkatv) | Nerd Font with Powerlevel10k glyphs | The canonical font recommended by Powerlevel10k; custom-patched for single-cell NF glyphs [CITED: github.com/romkatv/powerlevel10k/blob/master/font.md] |

### Supporting

No additional dependencies required.

### Alternatives Considered

| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| `Typeface.createFromAsset()` | `res/font/` XML font resource | Font resources compile into R file and work with XML layouts, but ConnectBot uses `Paint.setTypeface()` directly, so asset loading is more direct and doesn't require resource XML wrappers |
| Powerlevel10k's MesloLGS NF | Nerd Fonts project Meslo Mono | Nerd Fonts Meslo Mono is the general NF patched version; Powerlevel10k's version has additional custom glyph tuning specifically for p10k prompts. REQUIREMENTS say "Powerlevel10k icons" so use the p10k version. |

## Architecture Patterns

### System Architecture Diagram

```
Font TTF (APK asset)
    |
    v
Typeface.createFromAsset(context.assets, "fonts/MesloLGS-NF-Regular.ttf")
    |
    v
TerminalFontProvider.fontCache (ConcurrentHashMap)
    |
    +---> ConsoleScreen: rememberTerminalTypefaceResultFromStoredValue("MESLO_LGS_NF")
    |         |
    |         v
    |     Terminal composable (typeface parameter)
    |
    +---> TerminalBridge: defaultPaint.typeface = loadedTypeface
              |
              v
          Paint.getTextWidths("X") --> charWidth (cell sizing)
```

### Recommended File Changes

```
app/src/main/assets/
  fonts/
    MesloLGS-NF-Regular.ttf          # NEW: Bundled font asset (~1.5MB)

app/src/main/java/org/connectbot/
  util/
    TerminalFont.kt                   # MODIFY: Add MESLO_LGS_NF enum entry
    TerminalFontProvider.kt           # MODIFY: Add asset-loading branch
  data/entity/
    Profile.kt                        # MODIFY: Update createDefault()
  ui/screens/profiles/
    ProfileEditorScreen.kt            # MODIFY: Font picker ordering
```

### Pattern 1: Asset-Based Font Loading in TerminalFontProvider

**What:** Add a code path that detects bundled (asset) fonts and loads them via `Typeface.createFromAsset()` instead of the Google Fonts API.
**When to use:** When the `TerminalFont` entry represents a bundled asset font (identified by a property on the enum or by checking `googleFontName.isBlank()` for non-SYSTEM_DEFAULT entries).

```kotlin
// Source: Android SDK Typeface API + existing TerminalFontProvider pattern
// In TerminalFontProvider, new method:
private fun loadBundledFont(assetPath: String): Typeface {
    val cacheKey = "bundled:${assetPath.lowercase()}"
    fontCache[cacheKey]?.let { return it }
    
    return try {
        val typeface = Typeface.createFromAsset(context.assets, assetPath)
        fontCache[cacheKey] = typeface
        typeface
    } catch (e: Exception) {
        Timber.e(e, "Failed to load bundled font: $assetPath")
        Typeface.MONOSPACE
    }
}
```

### Pattern 2: Enum Entry with Asset Path

**What:** Extend `TerminalFont` enum to support bundled fonts via an `assetPath` property.
**When to use:** For fonts bundled as APK assets rather than downloaded from Google Fonts.

```kotlin
// Source: Existing TerminalFont enum pattern
enum class TerminalFont(
    val displayName: String,
    val googleFontName: String,
    val assetPath: String? = null  // NEW: path within assets/ for bundled fonts
) {
    MESLO_LGS_NF("MesloLGS NF", "", "fonts/MesloLGS-NF-Regular.ttf"),
    SYSTEM_DEFAULT("Default (Monospace)", ""),
    JETBRAINS_MONO("JetBrains Mono", "JetBrains Mono"),
    // ... rest unchanged
}
```

### Pattern 3: Font Picker Ordering

**What:** Modify `FontFamilySelector` to place MesloLGS NF at the top.
**When to use:** When building the font dropdown options list.

```kotlin
// Source: Existing ProfileEditorScreen FontFamilySelector pattern
// Current: TerminalFont.entries.map { ... }
// New: Partition entries to put bundled fonts first, then alphabetically
val bundledFonts = TerminalFont.entries.filter { it.assetPath != null }
val downloadableFonts = TerminalFont.entries.filter { it.assetPath == null && it != TerminalFont.SYSTEM_DEFAULT }
val presetOptions = listOf(TerminalFont.SYSTEM_DEFAULT) + bundledFonts + downloadableFonts
```

### Anti-Patterns to Avoid
- **Loading asset font on main thread:** `Typeface.createFromAsset()` does file I/O. Always call on IO dispatcher or cache the result. The existing `TerminalFontProvider` pattern handles this correctly.
- **Duplicating font loading logic:** Do NOT create a separate provider for bundled fonts. Integrate into the existing `TerminalFontProvider` to reuse its cache and async loading patterns.
- **Hardcoding asset paths in multiple places:** Define the asset path once (in the enum) and reference it from there. Prevents path string drift.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Nerd Font glyph width calculation | Custom wcwidth() implementation | Trust MesloLGS NF built-in metrics | MesloLGS NF is specifically patched to constrain NF glyphs to single-cell width; the font's own metrics handle this [CITED: github.com/ryanoasis/nerd-fonts/discussions/1103] |
| Font caching | Custom file-based cache | `TerminalFontProvider.fontCache` (ConcurrentHashMap) | Already exists and handles concurrent access; asset fonts load fast enough that persistent disk cache is unnecessary |
| Font fallback logic | Custom fallback chain | Existing `FontLoadingState` sealed class + `Typeface.MONOSPACE` fallback | Already handles Loading/Loaded/Error states with proper fallback |

**Key insight:** The MesloLGS NF font from Powerlevel10k is specifically patched so that all Nerd Font glyphs fit within a single monospace cell width. The terminal's existing cell-width measurement (`Paint.getTextWidths("X")`) will correctly establish the cell grid, and the patched glyphs will fit within it. Do not implement custom width clamping unless runtime testing reveals rendering issues.

## Common Pitfalls

### Pitfall 1: Font Not Found at Runtime
**What goes wrong:** `Typeface.createFromAsset()` throws `RuntimeException` if the asset path is wrong.
**Why it happens:** Typo in path, wrong directory structure, or font file not included in APK.
**How to avoid:** Use a constant for the asset path defined in the `TerminalFont` enum. Write a unit test that verifies the asset exists via `context.assets.open()`.
**Warning signs:** Font fallback to Monospace in debug builds.

### Pitfall 2: Font Picker Not Showing MesloLGS NF in OSS Flavor
**What goes wrong:** The `FontFamilySelector` currently guards preset fonts behind `BuildConfig.HAS_DOWNLOADABLE_FONTS`. On the `oss` flavor (`HAS_DOWNLOADABLE_FONTS = false`), only `SYSTEM_DEFAULT` is shown.
**Why it happens:** The current code uses `HAS_DOWNLOADABLE_FONTS` as a gate for ALL preset fonts, but bundled fonts should be available regardless.
**How to avoid:** Separate bundled fonts from downloadable fonts in the picker logic. Bundled fonts (those with `assetPath != null`) should always appear. Downloadable fonts respect the `HAS_DOWNLOADABLE_FONTS` flag.
**Warning signs:** Testing only in `google` flavor and missing the `oss` flavor regression.

### Pitfall 3: TerminalBridge Not Applying Loaded Font
**What goes wrong:** `TerminalBridge` initializes `defaultPaint.typeface = Typeface.MONOSPACE` in its constructor and stores `fontFamily` but may not apply the loaded typeface to Paint.
**Why it happens:** The bridge currently loads `fontFamily` from the profile but the Compose console screen handles the actual font display via `rememberTerminalTypefaceResultFromStoredValue()` and passes it to the `Terminal` composable. The bridge's Paint may be used for measurement only.
**How to avoid:** Verify the data flow: if the Compose Terminal composable handles rendering with the correct typeface, the bridge's Paint just needs consistent cell-width measurement. Ensure the bridge also gets the correct Typeface for its `defaultPaint` so `charWidth` and `charHeight` measurements are accurate.
**Warning signs:** Correct font in terminal display but incorrect cell sizing (characters overlapping or gaps).

### Pitfall 4: APK Size Surprise
**What goes wrong:** MesloLGS NF Regular TTF is approximately 1.5MB, which increases APK size noticeably.
**Why it happens:** Nerd Fonts contain thousands of glyphs (~3600+ icons).
**How to avoid:** This is expected and documented in project constraints. Only bundle Regular weight (D-03). Verify actual file size and document it.
**Warning signs:** CI/CD APK size checks failing if they exist.

### Pitfall 5: Font Loading Race in TerminalFontCompose
**What goes wrong:** `rememberTerminalTypefaceResultFromStoredValue()` currently routes to Google Fonts when it sees a preset font name. If `MESLO_LGS_NF` is a preset but has blank `googleFontName`, it will resolve to blank and fall back to MONOSPACE, appearing as a "load failed."
**Why it happens:** The current code path: `TerminalFont.getGoogleFontName(storedValue)` returns `""` for fonts with blank `googleFontName`, which triggers the "blank = use fallback" path.
**How to avoid:** Add an asset-font check before the Google Fonts path in `rememberTerminalTypefaceResultFromStoredValue()`. Similar to how `LocalFontProvider.isLocalFont()` is checked first, check for bundled asset fonts first.
**Warning signs:** "Failed to load font" snackbar appearing when MesloLGS NF is selected.

## Code Examples

### Loading a Bundled Font from Assets

```kotlin
// Source: Android SDK Typeface API [VERIFIED: developer.android.com/reference/android/graphics/Typeface]
val typeface = Typeface.createFromAsset(context.assets, "fonts/MesloLGS-NF-Regular.ttf")
// typeface is now ready for Paint.setTypeface() or Compose usage
```

### Checking Asset Existence (for testing)

```kotlin
// Source: Android AssetManager API
fun assetExists(context: Context, path: String): Boolean {
    return try {
        context.assets.open(path).use { true }
    } catch (e: IOException) {
        false
    }
}
```

### Integration Point: TerminalFontCompose Update

```kotlin
// Source: Existing TerminalFontCompose.kt pattern, modified for bundled fonts
// In rememberTerminalTypefaceResultFromStoredValue(), add before Google Fonts path:

// Check if it's a bundled asset font
val presetFont = TerminalFont.fromName(storedValue)
if (presetFont != null && presetFont.assetPath != null) {
    val loadedTypeface = try {
        Typeface.createFromAsset(context.assets, presetFont.assetPath)
    } catch (e: Exception) {
        Timber.e(e, "Failed to load bundled font: ${presetFont.assetPath}")
        fallback
    }
    typeface = loadedTypeface
    loadFailed = loadedTypeface == fallback
    isLoading = false
    return@LaunchedEffect
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| Google Downloadable Fonts only | Bundled asset + downloadable | This phase | OSS flavor gets a proper terminal font without Google Play Services |
| System Monospace default | MesloLGS NF default | This phase | Nerd Font glyphs work out of box for new profiles |

**Deprecated/outdated:**
- None relevant to this phase.

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | MesloLGS NF Regular TTF is approximately 1.5MB | Pitfall 4 | Low -- only affects APK size documentation, not functionality |
| A2 | MesloLGS NF glyphs fit within single monospace cell width without explicit clamping | Don't Hand-Roll | Medium -- if glyphs overflow cells, would need width clamping in rendering layer. Mitigated by the font being specifically patched for this. Discretion area: verify at runtime. |
| A3 | `TerminalBridge.defaultPaint` is used for cell measurement and the Compose Terminal composable handles actual rendering | Pitfall 3 | Medium -- if bridge Paint is also used for rendering, the font must be applied there too |

## Open Questions

1. **MesloLGS NF font file source and licensing**
   - What we know: The font is from romkatv/powerlevel10k-media repo, derived from Apple's Menlo (Bitstream Vera Sans Mono lineage), patched with Nerd Fonts glyphs. License is Apache License 2.0 for the patching scripts; the underlying font carries SIL OFL. [CITED: github.com/romkatv/powerlevel10k/blob/master/font.md]
   - What's unclear: The exact license terms for redistribution within an APK. SIL OFL permits redistribution and bundling, but should be verified.
   - Recommendation: Include the font's LICENSE file in the assets directory alongside the TTF. [ASSUMED]

2. **Bridge Paint vs Compose Terminal rendering**
   - What we know: `ConsoleScreen` passes `fontResult.typeface` to the `Terminal` composable. `TerminalBridge` uses `defaultPaint` for cell measurement.
   - What's unclear: Whether `TerminalBridge.defaultPaint` also needs the loaded Typeface for correct cell width calculation, or if the Terminal composable handles its own measurement.
   - Recommendation: During implementation, verify by checking what the `Terminal` composable does with the `typeface` parameter. If it creates its own Paint, the bridge Paint may be irrelevant for rendering but still needs correct typeface for any service-layer calculations.

## Validation Architecture

### Test Framework

| Property | Value |
|----------|-------|
| Framework | JUnit 4.13.2 + Robolectric 4.16.1 |
| Config file | Configured via `app/build.gradle.kts` |
| Quick run command | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFont*"` |
| Full suite command | `./gradlew testOssDebugUnitTest` |

### Phase Requirements to Test Map

| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| FONT-01 | MesloLGS NF TTF asset exists and is loadable | unit (Robolectric) | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFontProviderTest"` | No -- Wave 0 |
| FONT-02 | `Profile.createDefault()` returns `fontFamily = "MESLO_LGS_NF"` | unit | `./gradlew testOssDebugUnitTest --tests "org.connectbot.data.entity.ProfileDefaultTest"` | No -- Wave 0 |
| FONT-03 | `TerminalFont.fromName("MESLO_LGS_NF")` resolves correctly; picker includes it in both flavors | unit | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFontTest"` | No -- Wave 0 |
| FONT-04 | Nerd Font glyphs render at correct single-cell width | manual | Visual verification in emulator with Powerlevel10k prompt | N/A -- manual |

### Sampling Rate
- **Per task commit:** `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFont*"` + `--tests "org.connectbot.data.entity.Profile*"`
- **Per wave merge:** `./gradlew testOssDebugUnitTest`
- **Phase gate:** Full suite green before `/gsd-verify-work`

### Wave 0 Gaps
- [ ] `app/src/test/java/org/connectbot/util/TerminalFontTest.kt` -- covers FONT-03 (enum resolution, display names, `fromName()`)
- [ ] `app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt` -- covers FONT-01 (asset font loading via Robolectric)
- [ ] `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` -- covers FONT-02 (default profile font family)

## Security Domain

Security enforcement is not directly relevant to this phase. Font bundling does not introduce authentication, session management, access control, cryptography, or input validation concerns.

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | no | -- |
| V3 Session Management | no | -- |
| V4 Access Control | no | -- |
| V5 Input Validation | no | Font name is from enum, not user input |
| V6 Cryptography | no | -- |

### Known Threat Patterns

None applicable. The TTF file is a static asset bundled at build time, not user-supplied content.

## Sources

### Primary (HIGH confidence)
- `TerminalFont.kt`, `TerminalFontProvider.kt`, `TerminalFontCompose.kt`, `LocalFontProvider.kt`, `Profile.kt`, `ProfileEditorScreen.kt`, `ConsoleScreen.kt`, `TerminalBridge.kt` -- direct codebase inspection
- [Android Typeface API reference](https://developer.android.com/reference/android/graphics/Typeface) -- `createFromAsset()` documentation [VERIFIED]

### Secondary (MEDIUM confidence)
- [Powerlevel10k font.md](https://github.com/romkatv/powerlevel10k/blob/master/font.md) -- MesloLGS NF font recommendation and download links [CITED]
- [Nerd Fonts discussion #1103](https://github.com/ryanoasis/nerd-fonts/discussions/1103) -- Mono variant single-cell glyph width behavior [CITED]
- [Nerd Fonts project](https://github.com/ryanoasis/nerd-fonts) -- Font variant naming conventions (Mono/NF/Propo) [CITED]

### Tertiary (LOW confidence)
- MesloLGS NF file size (~1.5MB) -- estimated from similar Nerd Font TTFs, not measured from actual file [ASSUMED]

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH -- uses only existing Android SDK APIs (`Typeface.createFromAsset`), no new dependencies
- Architecture: HIGH -- existing codebase has clear font loading patterns; integration points are well-defined
- Pitfalls: HIGH -- identified from direct code reading; the `HAS_DOWNLOADABLE_FONTS` guard (Pitfall 2) and the `getGoogleFontName` blank path (Pitfall 5) are verified from source

**Research date:** 2026-04-15
**Valid until:** 2026-05-15 (stable -- Android Typeface API and font bundling are mature patterns)
