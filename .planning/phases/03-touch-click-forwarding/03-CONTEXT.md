# Phase 3: Touch Click Forwarding - Context

**Gathered:** 2026-04-18
**Status:** Ready for planning

<domain>
## Phase Boundary

When the remote application has enabled mouse reporting (tracked by Phase 2), translate single-finger taps on the terminal canvas into mouse click escape sequences sent up the transport stream at the correct row/column position. When mouse reporting is disabled, taps continue to fall through to existing UI behavior (soft keyboard show, selection gestures handled by termlib).

**Success criteria locked** (from ROADMAP.md):
1. Tapping a terminal cell sends a left-click event at the correct row/column position to the remote host
2. In tmux, tapping a pane selects it and tapping a window tab switches to it
3. In vim, tapping a position moves the cursor there; in nano, tapping places the cursor at that position
4. In mc (Midnight Commander), tapping a panel item selects it

**In scope:** Single-finger left-click tap forwarding with press + release events, using the encoding selected by the remote application (SGR extended or X11 normal), sent only when `TerminalBridge.mouseReportingState` is `Enabled`.

**Out of scope** (per REQUIREMENTS.md):
- Right-click / long-press mouse (MOUSE-V2-01 — deferred to v2)
- Mouse drag / motion tracking (MOUSE-V2-02/03 — deferred to v2)
- Scroll wheel events (Phase 4)
- Alternate-screen vs main-screen decision logic (Phase 4)
- Termlib modifications (constraint — app-layer only)

</domain>

<decisions>
## Implementation Decisions

### Tap Interception Strategy

- **D-01:** Wrap termlib's `Terminal` composable in a Compose `Box` that applies `Modifier.pointerInput` to capture tap coordinates. termlib's `onTerminalTap: () -> Unit` callback is coordinate-less and cannot be used for cell targeting. We cannot modify termlib (hard constraint). An outer `pointerInput` layer is the only app-layer option.
  - Placement: `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` around the existing `Terminal(...)` call (lines 497-519).
  - Detector: `detectTapGestures(onTap = { offset -> ... })` from `androidx.compose.foundation.gestures`.
  - Pass order: run the outer `pointerInput` on the **same Box that wraps Terminal**, so termlib's internal gesture handling still runs for long-press/drag when we don't consume the event. `detectTapGestures` only fires on confirmed single-tap (not long-press, not drag), which naturally avoids clobbering termlib's selection gestures.

- **D-02:** Tap forwarding is **gated** on `TerminalBridge.mouseReportingState`:
  - `Disabled` → don't intercept; call existing `onTerminalTap` (shows soft keyboard, resets title bar timer) — current UX preserved exactly.
  - `Enabled(encoding)` → encode + send mouse press + release bytes up the transport; STILL call `handleTerminalInteraction()` afterwards so the title bar + extra keyboard auto-hide timer resets on interaction (consistent with the UX invariant that any user touch keeps the UI awake).

- **D-03:** **Single-finger single-tap only.** Long-press, drag, multi-touch, and two-finger gestures are NOT intercepted by this layer — they continue to flow through to termlib for selection / zoom. `detectTapGestures(onTap = ...)` enforces this naturally.

### Coordinate Mapping (pixel → row/column)

- **D-04:** Compute character cell dimensions from the terminal's `Typeface` + `fontSize` using `android.graphics.Paint.measureText("M")` (monospace width) and `Paint.FontMetrics.descent - FontMetrics.ascent` (line height). This matches what termlib does internally for rendering (verified in RESEARCH.md §Pitfall 3 via decompiled `TerminalKt.calculateDimensions`).
  - The cell width and height must be derived from the SAME typeface/fontSize that termlib uses so column/row positions line up with rendered glyphs.
  - **Correction vs earlier draft:** termlib's `TERMINAL_BORDER_WIDTH = 2dp` (not 4dp — verified via bytecode) AND it is applied via `Modifier.border(...)` which draws the stroke INSIDE the composable bounds without adding layout padding. As a result, at zoom 1.0x the tap `Offset` maps directly to cell coords: `col = floor(offset.x / cellWidth) + 1; row = floor(offset.y / cellHeight) + 1`. **No border subtraction is needed.** Pitfall 2 in RESEARCH.md flags a Wave-1 smoke test to confirm row/col 1,1 lands correctly.
  - Clamp the resulting row/column to `[1, dimensions.rows]` and `[1, dimensions.columns]` (1-based, per mouse protocol).

- **D-05:** **New file** `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` (pure-JVM helper, Robolectric-free tests). It computes cell width + cell height given `Typeface`, `fontSize`, `density`. Exposes:
  ```
  data class CellMetrics(val cellWidthPx: Float, val cellHeightPx: Float, val borderPx: Float)
  fun computeCellMetrics(typeface: Typeface, fontSizeSp: Float, density: Density): CellMetrics
  fun pixelToCell(offset: Offset, metrics: CellMetrics, dimensions: TerminalDimensions): Pair<Int, Int>
  ```
  - Pure function `pixelToCell` is unit-testable without Robolectric (takes raw floats + ints).
  - `computeCellMetrics` is unit-testable with a Paint instance; may need Robolectric for `Paint.measureText` — if so, separate into a `CellMetricsComputation` that takes `measureText` as a lambda for pure tests.

- **D-06:** Cell metrics are **computed once per tap event** (not cached across taps) to stay correct after font-size changes (Ctrl+Shift+= and volume-key resizing already exist — see `currentBridge.increaseFontSize()` in ConsoleScreen). Acceptable because `Paint.measureText` on a short string is cheap and taps are infrequent.

### Mouse Event Encoding

- **D-07:** **New file** `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` (pure-JVM, mirrors Phase 2 `MouseSequenceParser` pattern for Robolectric-free testing).
  - Class (or `object`) with method:
    ```
    fun encodeClick(
        button: MouseButton,     // LEFT (= 0 base)
        row: Int,                // 1-based
        col: Int,                // 1-based
        eventType: MouseEventType, // PRESS, RELEASE
        encoding: MouseEncodingFormat // from MouseReportingState.Enabled
    ): ByteArray
    ```
  - `MouseButton` enum: currently just `LEFT` (extensible; right/middle/wheel deferred to Phase 4+).
  - `MouseEventType` enum: `PRESS`, `RELEASE`.
  - For X11_NORMAL: emit `ESC [ M <Cb+32> <Cx+32> <Cy+32>` (6 bytes). Button code 0 for press, 3 for release, each +32.
  - For SGR_EXTENDED: emit `ESC [ < <Cb> ; <Cx> ; <Cy> M` (press) or `... m` (release). Button code is 0 for press and release (the terminator letter distinguishes them).

- **D-08:** **X11 legacy coordinate overflow:** X11 NORMAL encoding can only represent coordinates 1-223 (byte - 32, max 255 - 32). If row or col would exceed 223, **clamp to 223**. Rationale: phones rarely render terminals above ~95 cols × 40 rows, and tmux/vim/nano targets for v1 all fit comfortably; a clamp is simpler than dropping events or auto-switching encodings, and matches how xterm handles the overflow.

- **D-09:** **Click semantics: send press + release as a paired sequence.** A Compose tap gesture doesn't distinguish press from release, so we synthesize both. tmux, vim, nano, and mc all require both events for the click to register correctly; press-only leaves the "button" stuck pressed in some apps.
  - On tap confirmed: emit press bytes, then immediately emit release bytes (both in one `TransportOperation.WriteData` — or two sequential operations; planner decides).
  - No artificial delay between press and release.

### Transport Send Path

- **D-10:** Add `TerminalBridge.sendMouseClick(row: Int, col: Int)` method (public on bridge) that:
  1. Checks `mouseReportingState.value` — returns silently if `Disabled`
  2. Calls `MouseEventEncoder.encodeClick(...)` twice (press, release) with the current encoding
  3. Sends both byte arrays via `transportOperations.trySend(TransportOperation.WriteData(bytes))` — reuses the existing injectString transport write path.
  - This method is what the Compose tap handler calls.
  - Unit-testable by injecting a fake `transportOperations` channel.

- **D-11:** **No changes to `Relay`.** Relay is inbound-only (bytes from remote → terminalEmulator). Phase 3 adds an outbound path (app → transport), which already exists for `injectString` via `transportOperations`. Phase 2 `MouseSequenceParser` stays in Relay untouched.

### Claude's Discretion

- Whether `MouseEventEncoder` is a class or an `object` — planner picks based on whether any state is needed.
- Whether `CellMetrics` computation should be split into two functions (one Android-API-dependent for Paint, one pure-JVM for the math) — planner decides during task breakdown.
- Exact test harness split (JUnit vs Robolectric) for `TerminalCellMetrics` — planner calls this based on whether `android.graphics.Paint` can be unit-tested without Robolectric.
- Whether to `consume()` the PointerEvent in the outer `pointerInput` when the tap is forwarded — planner verifies this doesn't break termlib's internal pointer handling via manual smoke test after wiring.

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Existing Phase 2 Artifacts (directly consumed by Phase 3)

- `app/src/main/java/org/connectbot/service/MouseReportingState.kt` — `MouseReportingState` sealed class and `MouseEncodingFormat` enum; Phase 3 reads `.value` and branches on encoding
- `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` — Reference implementation style for pure-JVM parsing; mirror this for `MouseEventEncoder` (same test pattern, same package)
- `.planning/phases/02-mouse-protocol-foundation/02-CONTEXT.md` — Phase 2 decisions (state storage, DECSET parsing) that Phase 3 builds on

### App Integration Points (files Phase 3 will modify)

- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — Add `sendMouseClick(row, col)` method; reuses existing `transportOperations` Channel (see line 79 `private val transportOperations` and line 522 `injectString`)
- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — Wrap the `Terminal(...)` call (~line 497-519) in a `Box` with `Modifier.pointerInput { detectTapGestures { ... } }`; gate on `mouseReportingState`

### Files Phase 3 Will Create

- `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` — Pure-JVM encoder for X11_NORMAL and SGR_EXTENDED mouse event bytes
- `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` — Pixel ↔ cell coordinate mapping helper
- Corresponding unit tests under `app/src/test/java/org/connectbot/service/` (Robolectric-free where possible, mirroring `MouseSequenceParserTest` pattern)

### Requirements & Protocol References

- `.planning/REQUIREMENTS.md` — MOUSE-01 (left-click at cell position) and MOUSE-07 (compatibility with tmux, nano, vim, mc) define acceptance criteria
- `.planning/ROADMAP.md` §"Phase 3" — Success criteria, dependencies, requirements mapping
- `.planning/PROJECT.md` §"Constraints" — "Mouse escape sequences must be written to the terminal stream without modifying the external termlib library" (hard constraint driving D-01)

### External Protocol References (ANSI/xterm — for encoder implementation)

- xterm Control Sequences documentation (https://invisible-island.net/xterm/ctlseqs/ctlseqs.html) §"Mouse Tracking":
  - X11 NORMAL (`CSI M CbCxCy`): Cb = button code + 32; Cx = col + 32; Cy = row + 32; all 1-based; max coord 223
  - SGR extended (`CSI < Cb ; Cx ; Cy M`): `M` = press, `m` = release; Cb NOT offset; coords NOT offset; 1-based; no coord limit
  - Left button press: Cb = 0. Release: Cb = 3 (X11) or Cb = 0 with `m` terminator (SGR).
  - Wheel-up / wheel-down / modifiers: Phase 4 territory, not Phase 3.

### termlib Surface (read-only — cannot modify)

- `Terminal(...)` composable signature (from termlib 0.0.29 bytecode):
  - `onTerminalTap: () -> Unit` — coordinate-less; do NOT rely on this for click forwarding
  - `onSelectionControllerAvailable`, `onHyperlinkClick`, etc. — unrelated to mouse forwarding
- `TerminalEmulator.dimensions: TerminalDimensions` — provides `.rows` and `.columns` for clamping
- `GestureType` enum (`Undetermined`, `Scroll`, `Selection`, `Zoom`, `HandleDrag`) — termlib's internal gesture taxonomy; outer `pointerInput` must not clobber these

### Prior Phase Context (chronological)

- `.planning/phases/01-nerd-font-bundling/01-CONTEXT.md` — Font system; not directly relevant to Phase 3 but establishes the `Typeface` pipeline we read for cell metrics
- `.planning/phases/02-mouse-protocol-foundation/02-CONTEXT.md` — **Primary Phase 3 dependency** — defines `mouseReportingState` StateFlow consumed here

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Patterns

- **Outbound transport writes via channel** (`TerminalBridge.kt:79` and `:522-530`):
  ```
  private val transportOperations = Channel<TransportOperation>(Channel.UNLIMITED)
  // ...
  fun injectString(string: String?) { ... transportOperations.trySend(TransportOperation.WriteData(bytes)) }
  ```
  → Phase 3 `sendMouseClick` uses exactly this path — no new transport plumbing.

- **Pure-JVM protocol parser pattern** (`MouseSequenceParser.kt`):
  - Byte-level parsing, no Android dependencies, testable without Robolectric
  - `MouseEventEncoder` should mirror this structure: pure Kotlin, testable with straight JUnit + AssertJ.

- **StateFlow consumption on main thread** (`ConsoleScreen.kt:484`):
  ```
  val fontSize by bridge.fontSizeFlow.collectAsState()
  ```
  → Tap handler should read `mouseReportingState` in-place (it's already a StateFlow; can collect or peek `.value`).

- **Paint-based text measurement** — `TerminalBridge.kt` imports `android.graphics.Paint` and `Typeface`. Termlib does this internally; we re-use the same APIs for cell width/height.

### Established Patterns

- **Sealed class + enum for protocol state** (Phase 2 set this pattern with `MouseReportingState` + `MouseEncodingFormat`) — repeat for Phase 3 with `MouseButton` enum + `MouseEventType` enum in `MouseEventEncoder.kt`.
- **Service-layer classes tested as plain JUnit** (`MouseSequenceParserTest` pattern, from Phase 2 summary) — extend to `MouseEventEncoderTest` and `TerminalCellMetricsTest`.

### Integration Points

- **Outer `pointerInput` placement:** Wrap the `Terminal(...)` call in `ConsoleScreen.kt` (~line 497) in a `Box(modifier = Modifier.pointerInput(bridge) { detectTapGestures { offset -> ... } })`. The `key` (`bridge`) ensures the pointerInput restarts when switching between multiple bridges.
- **Existing `onTerminalTap` callback** stays wired to `handleTerminalInteraction()` (keyboard show / title bar). Our forwarder calls `handleTerminalInteraction()` too so UX is unchanged.
- **Font size reactivity:** `bridge.fontSizeFlow` already drives `initialFontSize` on Terminal. Cell metrics computed at tap time will pick up current font size automatically.

### No Changes Needed (Yet)

- `Relay` — inbound-only, untouched by Phase 3.
- `termlib` — cannot be modified (hard constraint); we read `TerminalEmulator.dimensions` only.
- `TerminalKeyListener` — desktop/hardware key path; Phase 3 touches touch path.
- `AbsTransport` / `SSH` / `Telnet` / `Local` — we reuse the existing `transportOperations` channel; no transport-layer changes.

</code_context>

<specifics>
## Specific Ideas

### Mouse event byte recipes (for the encoder)

Left-click at (col=5, row=3), press then release:

- **X11_NORMAL (DECSET 1000/1002/1003 without 1006):**
  - Press:   `1B 5B 4D 20 25 23` → `ESC [ M <0+32> <5+32> <3+32>` → `ESC[M !%#` (button 0 = left press)
  - Release: `1B 5B 4D 23 25 23` → `ESC [ M <3+32> <5+32> <3+32>` → `ESC[M#%#` (button 3 = release)

- **SGR_EXTENDED (DECSET 1006):**
  - Press:   `ESC [ < 0 ; 5 ; 3 M` → `1B 5B 3C 30 3B 35 3B 33 4D`
  - Release: `ESC [ < 0 ; 5 ; 3 m` → `1B 5B 3C 30 3B 35 3B 33 6D`

### Verification smoke tests (for after implementation)

1. Connect to localhost/Linux VM, run `tmux`; tap a pane → cursor moves to that pane (MOUSE-07 partial).
2. Run `vim`; tap a character → cursor jumps there.
3. Run `nano`; tap middle of a line → cursor positions at tap.
4. Run `mc`; tap a file in a panel → file highlights.
5. Run plain `bash` (no mouse reporting); tap → soft keyboard shows (existing behavior preserved, no garbage in input).
6. Toggle mouse mode mid-session (e.g., `enter vim` → exit to bash) and verify state flips behavior correctly.

### Anti-patterns to avoid

- **Don't cache cell metrics across sessions** — font size is user-mutable; cache per tap only if needed.
- **Don't bypass `transportOperations`** — writing directly to transport from Compose-thread breaks the bridge's coroutine invariants.
- **Don't forward taps when `mouseReportingState` is `Disabled`** — breaks existing soft-keyboard and selection UX.

</specifics>

<deferred>
## Deferred Ideas

Surfaced during analysis but belong in other phases or v2:

- **Right-click via long-press** — MOUSE-V2-01 (deferred to v2 per REQUIREMENTS.md). The `MouseEventEncoder` API is extensible (`MouseButton` enum) to accept this later without rework.
- **Drag / motion tracking** — MOUSE-V2-02/03 (deferred to v2). Not part of Phase 3 tap scope.
- **Scroll wheel events** — Phase 4 scope (MOUSE-02/05/06). `MouseEventEncoder` can be extended in Phase 4 with `WHEEL_UP` / `WHEEL_DOWN` buttons.
- **Alternate-screen vs main-screen switching** — Phase 4 scope. Phase 3 does not need to know about screen buffers; it simply gates on `mouseReportingState`.
- **Modifier keys on click** (Shift/Ctrl/Alt + click) — Not in MOUSE-01 acceptance criteria. `MouseEventEncoder` API should leave room (button code supports modifier bits 4/8/16) but Phase 3 always sends base button 0.

</deferred>

---

*Phase: 03-touch-click-forwarding*
*Context gathered: 2026-04-18*
