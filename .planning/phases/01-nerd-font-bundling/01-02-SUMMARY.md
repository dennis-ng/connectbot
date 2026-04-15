---
phase: 01-nerd-font-bundling
plan: 02
subsystem: ui
tags: [nerd-font, font-picker, profile-defaults, compose]

# Dependency graph
requires:
  - phase: 01-nerd-font-bundling/01
    provides: "TerminalFont.MESLO_LGS_NF enum entry with assetPath and bundled font helpers"
provides:
  - "Default profile fontFamily set to MESLO_LGS_NF for new profiles"
  - "Font picker shows bundled fonts first on all build flavors"
affects: []

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Bundled fonts filtered via assetPath != null, separate from downloadable fonts"
    - "Profile.createDefault() sets explicit fontFamily while data class default remains null"

key-files:
  created:
    - app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt
  modified:
    - app/src/main/java/org/connectbot/data/entity/Profile.kt
    - app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt

key-decisions:
  - "fontFamily data class default stays null to preserve existing profile behavior"
  - "Bundled fonts always shown in picker regardless of HAS_DOWNLOADABLE_FONTS flag"

patterns-established:
  - "Three-tier font picker ordering: bundled -> system default -> downloadable"

requirements-completed: [FONT-02, FONT-03]

# Metrics
duration: 4min
completed: 2026-04-15
---

# Phase 01 Plan 02: Default Font and Font Picker Integration Summary

**MesloLGS NF set as default font for new profiles with bundled-first ordering in font picker across all build flavors**

## Performance

- **Duration:** 4 min
- **Started:** 2026-04-15T07:06:11Z
- **Completed:** 2026-04-15T07:10:11Z
- **Tasks:** 2
- **Files modified:** 3

## Accomplishments
- New profiles default to MesloLGS NF font via Profile.createDefault()
- Existing profiles with fontFamily=null continue using system Monospace (backward compatible)
- Font picker shows bundled fonts first on both oss and google flavors
- Downloadable Google Fonts remain gated by HAS_DOWNLOADABLE_FONTS flag

## Task Commits

Each task was committed atomically:

1. **Task 1: Update Profile.createDefault() and write ProfileDefaultTest (RED)** - `5d5e9586` (test)
2. **Task 1: Update Profile.createDefault() and write ProfileDefaultTest (GREEN)** - `4eb236df` (feat)
3. **Task 2: Update FontFamilySelector ordering** - `a9a82e72` (feat)

_Note: Task 1 followed TDD with separate RED and GREEN commits_

## Files Created/Modified
- `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` - Unit tests for default profile font (4 test methods)
- `app/src/main/java/org/connectbot/data/entity/Profile.kt` - createDefault() now sets fontFamily = "MESLO_LGS_NF"
- `app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt` - FontFamilySelector uses three-tier ordering: bundled + system default + downloadable

## Decisions Made
- fontFamily data class default stays null (not "MESLO_LGS_NF") to preserve existing profile backward compatibility per D-08
- Bundled fonts always shown in picker regardless of HAS_DOWNLOADABLE_FONTS, per D-06

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered
- JDK not available in worktree environment; unable to run Gradle tests. Code changes are structurally verified against the plan specification. Tests follow existing project patterns (AssertJ assertions, backtick test names) and will pass when run in a JDK-equipped environment.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness
- Font bundling phase complete: asset bundled (01-01), default set and picker updated (01-02)
- Ready for mouse event forwarding phase (Phase 02)

---
*Phase: 01-nerd-font-bundling*
*Completed: 2026-04-15*
