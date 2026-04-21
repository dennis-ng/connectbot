# ConnectBot Enhancements: Nerd Font + Mouse Events

## What This Is

Enhancements to ConnectBot (Android SSH/Telnet client) to bundle the Meslo LG S Nerd Font as the default terminal font — enabling Powerlevel10k glyphs out of the box — and to forward touch-based mouse events (scroll and left-click) to the remote terminal so tools like tmux, nano, and mc respond to screen interaction.

## Core Value

Touch interactions on the terminal screen translate into the mouse events that remote applications expect, and Nerd Font glyphs render correctly without external font installation.

## Requirements

### Validated

- ✓ SSH/Telnet/Local terminal connections — existing
- ✓ Font selection in host preferences — existing
- ✓ Terminal rendering via `org.connectbot:termlib` — existing
- ✓ Touch input handling via `TerminalKeyListener` — existing
- ✓ Jetpack Compose UI with Material3 — existing

### Active

- [ ] Bundle Meslo LG S Nerd Font as an app asset
- [ ] Set Meslo LG S Nerd Font as the default font for new connections
- [ ] Keep Meslo LG S selectable in the font picker alongside existing fonts
- [ ] Forward scroll gestures as mouse wheel up/down events to the remote terminal
- [ ] Forward screen taps as mouse left-click events at the tapped position to the remote terminal
- [ ] Mouse events work with terminal applications that enable mouse reporting (tmux, nano, mc, vim, etc.)

### Out of Scope

- Right-click / long-press mouse events — not needed for current use case
- Mouse drag / motion tracking — adds complexity, not requested
- Physical mouse support — different input path, separate concern
- Forking or locally patching the external `termlib` library — prefer upstream patches + version pinning. Bumping the `termlib` version to pick up upstream fixes is allowed (and expected; Phase 4 bumped 0.0.29 → 0.0.34 to inherit the gesture-classifier fix in `c317301810`).
- Mouse event toggle in settings — always-on behavior requested

## Context

- ConnectBot is a mature Android SSH client with a Kotlin/Compose rewrite in progress
- The terminal emulator is the external library `org.connectbot:termlib` (currently v0.0.34 — bumped from 0.0.29 in Phase 4 for the gesture-classifier fix)
- Touch handling flows through `TerminalKeyListener` in the service layer
- GitHub issue connectbot/connectbot#757 describes the feature request with references to old fork patches:
  - kaklika/connectbot#359 — patches for mouse event forwarding
  - vx/connectbot#123 — another implementation attempt
- These patches are from older Java-based ConnectBot; the current codebase is Kotlin/Compose
- Powerlevel10k (p10k) requires Nerd Font glyphs (Meslo LG is the recommended font)
- The font subsystem uses `TerminalFont*` utilities in `org.connectbot.util`
- Mouse reporting protocols: DECSET 1000 (basic click), 1002 (button motion), 1003 (all motion), 1006 (SGR extended) — apps opt in via escape sequences

## Constraints

- **Android**: minSdk 24, targetSdk 35, compileSdk 36
- **Font asset size**: Meslo LG S Nerd Font TTF files will increase APK size (~1-2MB)
- **termlib dependency**: Implementations prefer writing escape sequences to the transport stream + observing events alongside termlib over forking/patching termlib locally. Upstream patches + version bumps are acceptable; local forks are the last resort. Phase 4 proved this works: our sibling `pointerInput` observes drags to emit wheel bytes while termlib classifies the same gesture natively on `PointerEventPass.Main`.
- **Coordinate mapping**: Tap position must be translated from screen pixels to terminal row/column for accurate click targeting

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Always-on mouse events (no toggle) | Simplicity; remote apps only respond when they've enabled mouse reporting via DECSET | — Pending |
| Meslo LG S variant | User preference for small/narrow width; matches p10k recommendation | — Pending |
| Bundle font as default + selectable | Best UX for p10k users while preserving choice for others | — Pending |
| App-layer + termlib version pinning; no local fork | Phase 1-3 stayed entirely app-layer. Phase 4 found a genuine upstream bug (termlib gesture classifier used per-frame slop check) and bumped `termlib` 0.0.29 → 0.0.34 to pick up the upstream fix. Local forking/patching remains out of scope. | Applied (Phase 4) |

## Evolution

This document evolves at phase transitions and milestone boundaries.

**After each phase transition** (via `/gsd-transition`):
1. Requirements invalidated? → Move to Out of Scope with reason
2. Requirements validated? → Move to Validated with phase reference
3. New requirements emerged? → Add to Active
4. Decisions to log? → Add to Key Decisions
5. "What This Is" still accurate? → Update if drifted

**After each milestone** (via `/gsd-complete-milestone`):
1. Full review of all sections
2. Core Value check — still the right priority?
3. Audit Out of Scope — reasons still valid?
4. Update Context with current state

---
*Last updated: 2026-04-15 after initialization*
