# Phase 3: Touch Click Forwarding - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-04-18
**Phase:** 03-touch-click-forwarding
**Mode:** `--auto` (all gray areas auto-selected, recommended defaults applied without interactive prompts)
**Areas discussed:** Tap interception, Coordinate mapping, Event encoding, Click semantics, Gating, Gesture coexistence, Code organization, Transport path, X11 overflow

---

## Tap Interception Strategy

| Option | Description | Selected |
|--------|-------------|----------|
| Outer `pointerInput` + `detectTapGestures` wrapping termlib's Terminal | Capture tap Offset in a Compose `Box` that wraps `Terminal(...)`. Works purely at app layer. | ✓ |
| Extend termlib with coord-aware `onTap(row, col)` callback | Cleanest API but violates the "no termlib changes" constraint. | |
| Custom low-level `awaitPointerEventScope` with `PointerEventPass.Initial` | More control but fragile; easy to break termlib's internal selection/zoom gestures. | |

**Rationale (auto):** Option 1 is the only app-layer-only choice that respects the termlib constraint. `detectTapGestures(onTap = ...)` only fires on confirmed single-tap, so long-press and drag fall through naturally.

---

## Coordinate Mapping (pixel → row/column)

| Option | Description | Selected |
|--------|-------------|----------|
| `Paint.measureText("M")` + `FontMetrics` for cell width/height; subtract termlib's 4dp border | Matches termlib's own rendering math → accurate. | ✓ |
| Divide canvas width/height by `dimensions.columns`/`rows` | Simple but ignores border and any padding → off-by-one errors at edges. | |
| Ask termlib to expose cell size | Blocked by "no termlib changes" constraint. | |

**Rationale (auto):** Accuracy matters — vim/nano cursor placement is the most visible success criterion. Using `Paint.measureText` with the same typeface guarantees column alignment.

---

## Mouse Event Byte Encoding

| Option | Description | Selected |
|--------|-------------|----------|
| Support both SGR_EXTENDED (1006) and X11_NORMAL (1000/1002/1003), branch on `mouseReportingState.encoding` | Covers all remote apps Phase 2 already parses; respects Phase 2's encoding state. | ✓ |
| SGR-only | Simpler but breaks tmux/nano if they negotiate legacy X11 only. | |
| X11-only | Most portable but SGR is what modern tmux prefers; wastes Phase 2's encoding tracking. | |

**Rationale (auto):** Phase 2 intentionally captured the encoding; Phase 3 must honor it.

---

## Click Semantics

| Option | Description | Selected |
|--------|-------------|----------|
| Press + release (synthesized from a single tap) | tmux / vim / nano / mc all require release to register the click cleanly. | ✓ |
| Press only | Risks "stuck button" in apps that expect a release. | |

**Rationale (auto):** Standard terminal behavior. The tap gesture has no native press/release distinction, so we synthesize both.

---

## Gating (behavior when mouse reporting is Disabled)

| Option | Description | Selected |
|--------|-------------|----------|
| Fall through to existing `onTerminalTap` (keyboard show, title bar reset); do not inject any bytes | Preserves current UX and matches Phase 2 "always-on, remote-gated" model. | ✓ |
| Always forward taps | Injects garbage into remote input when remote apps aren't in mouse mode — breaks bash/zsh. | |

**Rationale (auto):** Required for existing tests and UX to keep passing.

---

## Coexistence with termlib's Selection / Zoom

| Option | Description | Selected |
|--------|-------------|----------|
| Intercept single-tap only (`detectTapGestures`); long-press/drag/multi-touch pass through to termlib | Lets users still select text by long-press, zoom with pinch. | ✓ |
| Intercept all pointer events | Destroys termlib's selection and zoom gestures. | |

**Rationale (auto):** `detectTapGestures` gives us exactly this contract by construction — long-press and drag are not detected as taps.

---

## Code Organization

| Option | Description | Selected |
|--------|-------------|----------|
| New `MouseEventEncoder.kt` + new `TerminalCellMetrics.kt` in `service/`; add `TerminalBridge.sendMouseClick()` | Mirrors Phase 2's `MouseSequenceParser` pattern; pure-JVM testability. | ✓ |
| Inline encoding + coord math in `ConsoleScreen.kt` | Poor testability, mixes Compose + protocol. | |
| Inline in `TerminalBridge.kt` | Makes bridge harder to unit-test; bridge already large. | |

**Rationale (auto):** Consistency with Phase 2 pattern; keeps Compose layer thin and protocol logic pure-JVM.

---

## Transport Send Path

| Option | Description | Selected |
|--------|-------------|----------|
| Reuse existing `transportOperations.trySend(TransportOperation.WriteData(...))` channel (same path as `injectString`) | Consistent with existing patterns; already handles backpressure and coroutine dispatch. | ✓ |
| New dedicated mouse channel | Unnecessary complexity. | |
| Direct transport write from Compose thread | Breaks bridge's coroutine invariants. | |

**Rationale (auto):** The channel is already there and designed for this.

---

## X11 Legacy Coordinate Overflow (col/row > 223)

| Option | Description | Selected |
|--------|-------------|----------|
| Clamp to 223 | Simplest; phones rarely exceed 95×40 in v1; matches xterm behavior. | ✓ |
| Drop the event | Silent failure → bad debug UX. | |
| Auto-switch to SGR | Unexpected mid-session behavior change. | |

**Rationale (auto):** Phone form factor makes this a theoretical edge case; clamp is xterm-compatible.

---

## Claude's Discretion

The following were explicitly left for the planner / executor:

- Whether `MouseEventEncoder` is a class or `object`
- Whether `TerminalCellMetrics` needs a Robolectric test split (`Paint.measureText` availability in pure JVM)
- Whether to call `PointerEvent.consume()` inside the outer `pointerInput` — verify via smoke test after wiring

## Deferred Ideas

(None surfaced during analysis beyond the already-deferred v2/Phase-4 items documented in REQUIREMENTS.md and captured in CONTEXT.md `<deferred>` section.)
