# Requirements: ConnectBot Nerd Font + Mouse Events

**Defined:** 2026-04-15
**Core Value:** Touch interactions translate into mouse events that remote apps expect, and Nerd Font glyphs render correctly without external font installation.

## v1 Requirements

Requirements for this milestone. Each maps to roadmap phases.

### Font Bundling

- [ ] **FONT-01**: App bundles MesloLGS NF (Mono variant) Regular weight TTF as an APK asset
- [ ] **FONT-02**: MesloLGS NF is set as the default font for newly created host profiles
- [ ] **FONT-03**: MesloLGS NF appears as a selectable option in the font picker alongside existing fonts
- [ ] **FONT-04**: Terminal renders Nerd Font glyphs (Powerlevel10k icons) correctly with proper single-cell width

### Mouse Event Forwarding

- [ ] **MOUSE-01**: Tapping the terminal screen sends a mouse left-click event at the tapped terminal cell position to the remote host
- [ ] **MOUSE-02**: Scroll gestures send mouse wheel up/down events to the remote host with natural scroll direction (swipe up = scroll down, content follows finger)
- [x] **MOUSE-03**: Mouse events are only sent when the remote application has enabled mouse reporting (DECSET 1000/1002/1003 state tracking)
- [x] **MOUSE-04**: Both SGR extended encoding (DECSET 1006) and legacy X11 normal encoding (DECSET 1000) are supported based on what the remote app requests
- [ ] **MOUSE-05**: On the alternate screen (vim, tmux, nano), scroll gestures forward as mouse wheel events to the remote app
- [ ] **MOUSE-06**: On the main screen (bash prompt), scroll gestures scroll the terminal scrollback buffer instead of forwarding mouse events
- [ ] **MOUSE-07**: Mouse click events work correctly with tmux (pane/window switching), nano (cursor placement), vim (cursor movement), and mc (panel navigation)

## v2 Requirements

Deferred to future release. Tracked but not in current roadmap.

### Mouse Enhancements

- **MOUSE-V2-01**: Right-click via long-press gesture
- **MOUSE-V2-02**: Mouse drag tracking (DECSET 1002 button-event tracking)
- **MOUSE-V2-03**: All-motion tracking (DECSET 1003)

### Font Enhancements

- **FONT-V2-01**: Bundle additional Nerd Font families (Fira Code, JetBrains Mono)
- **FONT-V2-02**: Pinch-to-zoom font size adjustment
- **FONT-V2-03**: Bundle Bold/Italic weights for MesloLGS NF

## Out of Scope

| Feature | Reason |
|---------|--------|
| Physical mouse/trackpad support | Different input path, separate concern from touch |
| Modifying termlib library | Changes stay in ConnectBot app layer |
| Mouse event on/off toggle in settings | Always-on behavior — remote apps control via DECSET |
| Multiple Nerd Font families in v1 | One font sufficient; reduces APK bloat |

## Traceability

Which phases cover which requirements. Updated during roadmap creation.

| Requirement | Phase | Status |
|-------------|-------|--------|
| FONT-01 | Phase 1 | Pending |
| FONT-02 | Phase 1 | Pending |
| FONT-03 | Phase 1 | Pending |
| FONT-04 | Phase 1 | Pending |
| MOUSE-01 | Phase 3 | Pending |
| MOUSE-02 | Phase 4 | Pending |
| MOUSE-03 | Phase 2 | Complete |
| MOUSE-04 | Phase 2 | Complete |
| MOUSE-05 | Phase 4 | Pending |
| MOUSE-06 | Phase 4 | Pending |
| MOUSE-07 | Phase 3 | Pending |

**Coverage:**
- v1 requirements: 11 total
- Mapped to phases: 11
- Unmapped: 0

---
*Requirements defined: 2026-04-15*
*Last updated: 2026-04-17 — MOUSE-03 and MOUSE-04 completed by Plan 02-01*
