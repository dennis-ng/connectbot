# Phase 1: Nerd Font Bundling - Context

**Gathered:** 2026-04-15
**Status:** Ready for planning

<domain>
## Phase Boundary

Bundle MesloLGS NF (Regular weight) as an APK asset and integrate it into the existing font system so it becomes the default terminal font for new profiles. Nerd Font glyphs (Powerlevel10k icons) must render correctly at proper single-cell width.

</domain>

<decisions>
## Implementation Decisions

### Font Delivery
- **D-01:** Bundle MesloLGS NF Regular weight TTF as an APK asset in `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf`
- **D-02:** Load via `Typeface.createFromAsset()` — works on both `oss` and `google` build flavors without Google Play Services dependency
- **D-03:** Regular weight only — Bold/Italic deferred to v2 (FONT-V2-03)

### Font Picker Integration
- **D-04:** Add `MESLO_LGS_NF` as a new entry in the `TerminalFont` enum, same tier as JetBrains Mono, Source Code Pro, etc.
- **D-05:** Special-case loading for this entry: use `Typeface.createFromAsset()` instead of the Google Fonts API path since the font is bundled, not downloaded
- **D-06:** Show MesloLGS NF at the top of the font picker list, then remaining fonts alphabetically

### Default Profile Behavior
- **D-07:** New profiles default to MesloLGS NF (`Profile.createDefault()` sets `fontFamily = "MESLO_LGS_NF"`)
- **D-08:** Existing profiles are untouched — no Room migration needed. `fontFamily = null` continues to mean system Monospace

### Claude's Discretion
- Glyph width handling: whether to trust the font's built-in metrics for single-cell width or add explicit width override logic in the rendering layer — decide during planning based on testing

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Font System
- `app/src/main/java/org/connectbot/util/TerminalFont.kt` — Enum of available terminal fonts; new entry goes here
- `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt` — Google Fonts loading provider; needs asset-loading special case
- `app/src/main/java/org/connectbot/util/TerminalFontCompose.kt` — Compose integration for font loading states
- `app/src/main/java/org/connectbot/util/LocalFontProvider.kt` — Local font loading (reference for asset loading pattern, not directly modified)

### Data Layer
- `app/src/main/java/org/connectbot/data/entity/Profile.kt` — Profile entity with `fontFamily` field; `createDefault()` needs update

### Requirements
- `.planning/REQUIREMENTS.md` — FONT-01 through FONT-04 define acceptance criteria

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `TerminalFont` enum: well-structured with `fromName()`, `getDisplayName()`, `isPresetFont()` — adding a new entry is straightforward
- `TerminalFontProvider`: has caching (`fontCache`), async loading, and Compose integration — asset loading needs a new code path but can reuse the cache
- `TerminalFontCompose.kt`: `rememberTerminalTypefaceResultFromStoredValue()` handles the full loading lifecycle — needs to route bundled fonts to asset loading
- `FontLoadingState` sealed class: Loading/Loaded/Error states already handle async font loading UI

### Established Patterns
- Font storage format: enum name string in `Profile.fontFamily` (e.g., `"JETBRAINS_MONO"`)
- Font loading: async with fallback to `Typeface.MONOSPACE`
- Font display: `TerminalFont.getDisplayName()` maps stored value to UI label
- Build flavors: `oss` has `HAS_DOWNLOADABLE_FONTS = false` — bundled asset approach avoids this limitation entirely

### Integration Points
- `Profile.createDefault()` — change default `fontFamily` from `null` to `"MESLO_LGS_NF"`
- `TerminalFont` enum — add new entry
- `TerminalFontProvider.loadFontSuspend()` / `loadFont()` — add asset-loading branch
- Font picker UI (likely in `ProfileEditorScreen.kt` or `SettingsScreen.kt`) — ensure new entry appears at top
- `app/src/main/assets/fonts/` — new directory for bundled TTF

</code_context>

<specifics>
## Specific Ideas

No specific requirements — open to standard approaches

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope

</deferred>

---

*Phase: 01-nerd-font-bundling*
*Context gathered: 2026-04-15*
