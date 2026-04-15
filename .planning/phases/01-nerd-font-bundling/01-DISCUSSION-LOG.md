# Phase 1: Nerd Font Bundling - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-04-15
**Phase:** 01-nerd-font-bundling
**Areas discussed:** Font delivery mechanism, Font picker integration, Default for existing users

---

## Font Delivery Mechanism

### How should MesloLGS NF be packaged in the APK?

| Option | Description | Selected |
|--------|-------------|----------|
| APK asset | Place TTF in app/src/main/assets/fonts/. Load via Typeface.createFromAsset(). Works on both oss and google flavors. | ✓ |
| Pre-copy to local storage | Copy TTF from assets to filesDir/fonts/ on first launch, then load via existing LocalFontProvider. | |
| You decide | Let Claude pick the best approach during planning. | |

**User's choice:** APK asset
**Notes:** Simplest approach, no runtime file I/O, works on both build flavors.

### Which weight(s) of MesloLGS NF should be bundled?

| Option | Description | Selected |
|--------|-------------|----------|
| Regular only | Bundle just MesloLGS-NF-Regular.ttf. Smallest APK impact (~600KB). Bold/Italic deferred to v2. | ✓ |
| Regular + Bold | Bundle Regular and Bold weights (~1.2MB). | |
| All 4 weights | Regular, Bold, Italic, Bold-Italic (~2.4MB). | |

**User's choice:** Regular only
**Notes:** Matches v2 deferral plan (FONT-V2-03).

---

## Font Picker Integration

### How should MesloLGS NF be represented in the font system?

| Option | Description | Selected |
|--------|-------------|----------|
| New 'bundled' category | Add a new prefix like 'bundled:' with clean separation from other font types. | |
| Add to TerminalFont enum | Add as a new enum entry, same as Source Code Pro etc. Special-case loading for asset. | ✓ |
| Treat as local font | Store as 'local:' prefix and pre-copy from assets. | |

**User's choice:** Add to TerminalFont enum
**Notes:** User initially selected "Treat as local font" but corrected to say they meant to treat it the same as the built-in fonts like Source Code Pro — i.e., a TerminalFont enum entry.

### Should MesloLGS NF appear at the top of the font picker list?

| Option | Description | Selected |
|--------|-------------|----------|
| Top of list | Show MesloLGS NF first, then the rest alphabetically. | ✓ |
| Alphabetical | Sort alphabetically with all other presets. | |
| You decide | Let Claude determine ordering during planning. | |

**User's choice:** Top of list
**Notes:** Makes the default font easy to find.

---

## Default for Existing Users

### What should happen to existing profiles that use system default font?

| Option | Description | Selected |
|--------|-------------|----------|
| New profiles only | Only new profiles default to MesloLGS NF. Existing profiles keep current font. | ✓ |
| Migrate existing defaults too | Existing profiles with fontFamily=null get migrated to MesloLGS NF. | |
| Migrate with opt-out | Migrate existing defaults with a one-time notification to revert. | |

**User's choice:** New profiles only
**Notes:** No migration complexity. Existing users can manually switch if desired.

---

## Claude's Discretion

- Glyph width handling (FONT-04 single-cell width) — skipped by user, left to Claude's judgment during planning

## Deferred Ideas

None — discussion stayed within phase scope.
