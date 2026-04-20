# Roadmap: ConnectBot Nerd Font + Mouse Events

## Overview

This milestone adds two capabilities to ConnectBot: bundled Nerd Font support for Powerlevel10k compatibility, and touch-based mouse event forwarding so terminal applications like tmux, vim, and nano respond to taps and scrolls. Font bundling comes first (independent, lower risk), followed by the mouse protocol foundation, then click and scroll event forwarding built on top of it.

## Phases

**Phase Numbering:**
- Integer phases (1, 2, 3): Planned milestone work
- Decimal phases (2.1, 2.2): Urgent insertions (marked with INSERTED)

Decimal phases appear between their surrounding integers in numeric order.

- [x] **Phase 1: Nerd Font Bundling** - Bundle MesloLGS NF as default font with correct glyph rendering
- [x] **Phase 2: Mouse Protocol Foundation** - Track DECSET mouse reporting state and support encoding formats
- [ ] **Phase 3: Touch Click Forwarding** - Translate screen taps into mouse click events at correct terminal positions
- [ ] **Phase 4: Scroll Gesture Forwarding** - Forward scroll gestures as mouse wheel events with context-aware behavior

## Phase Details

### Phase 1: Nerd Font Bundling
**Goal**: Nerd Font glyphs render correctly out of the box for new and existing users
**Depends on**: Nothing (first phase)
**Requirements**: FONT-01, FONT-02, FONT-03, FONT-04
**Success Criteria** (what must be TRUE):
  1. A new host profile uses MesloLGS NF as its font without user intervention
  2. User can select MesloLGS NF from the font picker when editing any host profile
  3. Powerlevel10k prompt icons and glyphs display correctly at proper single-cell width in a terminal session
**Plans:** 2 plans

Plans:
- [x] 01-01-PLAN.md — Bundle font asset, add MESLO_LGS_NF enum entry, integrate asset loading into TerminalFontProvider and TerminalFontCompose
- [x] 01-02-PLAN.md — Set MesloLGS NF as default for new profiles, update font picker ordering for all flavors
**UI hint**: yes

### Phase 2: Mouse Protocol Foundation
**Goal**: ConnectBot tracks whether the remote application has enabled mouse reporting and which encoding it requests
**Depends on**: Phase 1
**Requirements**: MOUSE-03, MOUSE-04
**Success Criteria** (what must be TRUE):
  1. When a remote application sends DECSET 1000/1002/1003 escape sequences, ConnectBot records that mouse reporting is active
  2. When the remote application sends DECRESET to disable mouse reporting, ConnectBot stops tracking mouse state
  3. ConnectBot distinguishes between SGR extended encoding (DECSET 1006) and legacy X11 normal encoding and records which the remote app requested
**Plans**: 2 plans

Plans:
- [x] 02-01-PLAN.md — MouseReportingState sealed class + MouseEncodingFormat enum + TerminalBridge StateFlow scaffold
- [x] 02-02-PLAN.md — Relay DECSET/DECRESET parsing to drive mouseReportingState

### Phase 3: Touch Click Forwarding
**Goal**: Users can tap the terminal screen to send mouse clicks that remote applications respond to
**Depends on**: Phase 2
**Requirements**: MOUSE-01, MOUSE-07
**Success Criteria** (what must be TRUE):
  1. Tapping a terminal cell sends a left-click event at the correct row/column position to the remote host
  2. In tmux, tapping a pane selects it and tapping a window tab switches to it
  3. In vim, tapping a position moves the cursor there; in nano, tapping places the cursor at that position
  4. In mc (Midnight Commander), tapping a panel item selects it
**Plans**: 3 plans

Plans:
- [x] 03-01-PLAN.md — MouseEventEncoder (X11 NORMAL + SGR EXTENDED byte encoding with encodeClickPair gate + clamp) and TerminalCellMetrics (pure-JVM pixelToCell + injected-measurer computeCellMetrics)
- [x] 03-02-PLAN.md — TerminalBridge.sendMouseClick wrapper + ConsoleScreen outer Box with pointerInput/detectTapGestures tap forwarding gated on mouseReportingState
- [x] 03-03-PLAN.md — Manual smoke-test matrix for MOUSE-07 compatibility (tmux/vim/nano/mc) + Pitfall 1 contingency for parent/child Compose pointer coexistence

### Phase 4: Scroll Gesture Forwarding
**Goal**: Scroll gestures interact naturally with both remote applications and the local scrollback buffer
**Depends on**: Phase 2
**Requirements**: MOUSE-02, MOUSE-05, MOUSE-06
**Success Criteria** (what must be TRUE):
  1. On the alternate screen (vim, tmux, nano), swiping up/down sends mouse wheel events to the remote application
  2. On the main screen (bash prompt), swiping up/down scrolls the local terminal scrollback buffer
  3. Scroll direction feels natural (content follows finger direction)
  4. In tmux, scroll gestures trigger scroll mode or navigate pane history
**Plans**: 4 plans

Plans:
- [x] 04-01-PLAN.md — AltScreenParser (DECSET 1049/1047/47) + TerminalBridge.alternateScreenActive StateFlow + Relay additive parser wiring
- [x] 04-02-PLAN.md — MouseEventEncoder wheel extension (MouseButton.WHEEL_UP/WHEEL_DOWN, encodeWheelEvent helper) + WheelDirection enum
- [ ] 04-03-PLAN.md — TerminalBridge.sendMouseWheel both-gates-must-pass bridge method + ConsoleScreen sibling scroll pointerInput with MOUSE-06 fall-through
- [ ] 04-04-PLAN.md — Manual smoke matrix for MOUSE-02/05/06 on-device verification (Pitfall 1 decisive MOUSE-06 validation)

## Progress

**Execution Order:**
Phases execute in numeric order: 1 -> 2 -> 3 -> 4

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Nerd Font Bundling | 2/2 | Complete | 2026-04-17 |
| 2. Mouse Protocol Foundation | 2/2 | Complete | 2026-04-17 |
| 3. Touch Click Forwarding | 0/0 | Not started | - |
| 4. Scroll Gesture Forwarding | 2/4 | In Progress|  |
