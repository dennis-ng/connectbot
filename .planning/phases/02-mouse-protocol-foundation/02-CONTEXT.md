# Phase 2: Mouse Protocol Foundation - Context

**Gathered:** 2026-04-18
**Status:** Ready for planning

<domain>
## Phase Boundary

Track mouse reporting state by monitoring DECSET/DECRESET escape sequences from the remote application. Distinguish between SGR extended encoding (DECSET 1006) and legacy X11 normal encoding (DECSET 1000/1002/1003). Expose this state so Phase 3 (touch click forwarding) and Phase 4 (scroll gesture forwarding) can decide whether to forward mouse events.

**Success criteria locked** (from ROADMAP.md):
1. When a remote application sends DECSET 1000/1002/1003 escape sequences, ConnectBot records that mouse reporting is active
2. When the remote application sends DECRESET to disable mouse reporting, ConnectBot stops tracking mouse state
3. ConnectBot distinguishes between SGR extended encoding (DECSET 1006) and legacy X11 normal encoding and records which the remote app requested

</domain>

<decisions>
## Implementation Decisions

### Mouse State Storage
- **D-01:** Mouse state lives in `TerminalBridge` as a `StateFlow<MouseReportingState>` property (immutable externally via `asStateFlow()`)
  - Follows existing pattern: TerminalBridge already exposes `fontSizeFlow` and `progressState` as StateFlow
  - Centralizes all terminal state in one coordinator
  - Reactive pattern matches Compose UI requirements for downstream phases
  - Private backing field: `_mouseReportingState: MutableStateFlow<MouseReportingState>`
  - Public exposure: `val mouseReportingState: StateFlow<MouseReportingState>`

- **D-02:** Mouse state sealed class: `MouseReportingState` with three states:
  ```
  sealed class MouseReportingState {
    object Disabled : MouseReportingState()
    data class Enabled(val encoding: MouseEncodingFormat) : MouseReportingState()
  }
  enum class MouseEncodingFormat {
    X11_NORMAL,      // DECSET 1000/1002/1003 — legacy encoding
    SGR_EXTENDED     // DECSET 1006 — extended SGR encoding
  }
  ```
  - Type-safe: can't query encoding when reporting is disabled
  - Covers all protocol states clearly
  - Extensible for future encoding formats

- **D-03:** Initial state: `Disabled` (remote app must explicitly enable via DECSET)
  - Most remote apps start with mouse reporting off
  - Safest assumption: only forward events when explicitly enabled
  - Reset to `Disabled` on `DECRESET` or session start

### DECSET/DECRESET Detection
- **D-04:** Parse escape sequences in `Relay` before they reach `terminalEmulator`
  - Relay already has raw byte stream from transport
  - Parse incoming data for DECSET/DECRESET patterns BEFORE calling `terminalEmulator.writeInput()`
  - Detect patterns:
    - `\x1b[?1000h` → DECSET 1000 (basic click)
    - `\x1b[?1002h` → DECSET 1002 (button motion)
    - `\x1b[?1003h` → DECSET 1003 (all motion)
    - `\x1b[?1006h` → DECSET 1006 (SGR extended)
    - `\x1b[?1000l` (and 1002l, 1003l, 1006l) → DECRESET (disable)
  - Extract encoding format from most recent DECSET (1006 overrides 1000/1002/1003)
  - Update `bridge._mouseReportingState` from Relay when state changes

- **D-05:** Relay modification approach:
  - Add `private fun parseMouseState(buffer: ByteArray, offset: Int, length: Int): MouseReportingState?` to Relay
  - Scans for DECSET/DECRESET in the byte buffer
  - Returns new state if found, null if no change
  - Call this BEFORE `terminalEmulator.writeInput()` to catch all sequences
  - Pass the bytes unchanged to terminalEmulator (don't consume them)

### Coordinate System (for downstream phases)
- **D-06:** No coordinate mapping logic in Phase 2 — just track state
  - Phase 2 is foundation only: what's enabled, which encoding
  - Phase 3 (touch clicks) will handle pixel→cell translation
  - Phase 4 (scroll gestures) will decide alternate screen vs main screen

### Default Behavior
- **D-07:** No configuration/settings toggle for mouse events
  - Always-on approach: remote apps control via DECSET (they already do)
  - No settings needed; phases 3/4 simply check state on touch

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Terminal State & Architecture
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — Central coordinator; add `_mouseReportingState` StateFlow and initial state
- `app/src/main/java/org/connectbot/service/Relay.kt` — Data pipeline from transport to terminalEmulator; add DECSET/DECRESET parsing
- `app/src/main/java/org/connectbot/util/` — New file: `MouseReportingState.kt` with sealed class and enum (or add to TerminalBridge file if keeping it small)

### Requirements & Protocol Reference
- `.planning/REQUIREMENTS.md` — MOUSE-03, MOUSE-04 define acceptance criteria
- `.planning/ROADMAP.md` — Phase 2 goal and success criteria
- ANSI/VT-100 escape sequences (reference during implementation):
  - `CSI ? num h` = DECSET (enable mode)
  - `CSI ? num l` = DECRESET (disable mode)
  - 1000, 1002, 1003 = mouse reporting modes (legacy X11 normal)
  - 1006 = SGR extended mouse reporting

### Prior Phase Context
- `.planning/phases/01-nerd-font-bundling/01-CONTEXT.md` — TerminalBridge architecture, existing StateFlow patterns

### Downstream Dependencies
- Phase 3 will read `mouseReportingState` StateFlow to decide whether to forward touch clicks
- Phase 4 will read `mouseReportingState` StateFlow to decide whether to forward scroll events

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Patterns
- **StateFlow pattern in TerminalBridge:**
  - `private val _fontSizeFlow = MutableStateFlow(-1f)`
  - `val fontSizeFlow: StateFlow<Float> = _fontSizeFlow.asStateFlow()`
  - Mouse state should follow exact same pattern for consistency

- **Relay data processing:**
  - Already decodes bytes → chars → terminal emulator
  - Parsing DECSET can happen on raw bytes before or after decode; recommend before to catch raw escape sequences

- **Sealed classes in codebase:**
  - `ServiceError` sealed class pattern in `service/ServiceError.kt`
  - `ConnectionState` enum in various places
  - MouseReportingState should follow similar sealed class + enum pattern

### Integration Points
- **TerminalBridge initialization:**
  - `init {}` block initializes `_fontSizeFlow` and other state
  - Add `_mouseReportingState = MutableStateFlow(MouseReportingState.Disabled)` here

- **Relay instantiation:**
  - `Relay` is instantiated in `TerminalBridge` with `bridge`, `transport`, `dispatchers`, `encoding`
  - Relay can access `bridge` to update mouse state via `bridge._mouseReportingState.value = newState`

- **Test considerations:**
  - Relay is testable via `Relay(mockBridge, mockTransport, dispatchers, "UTF-8")`
  - DECSET parsing can be unit-tested independently

### No Changes Needed (Yet)
- termlib (`org.connectbot:termlib`) — Phase 2 doesn't modify it; just observes its input
- TerminalKeyListener — Phase 2 doesn't touch input handling (Phase 3 will)
- ConsoleScreen — Phase 2 doesn't need UI exposure (Phase 3/4 will read state)

</code_context>

<specifics>
## Specific Ideas

**DECSET parsing implementation note:**
Use a simple regex or character-by-character state machine to detect patterns. Keep it straightforward — termlib already handles the escapes, we just need to observe them. Pattern detection order:
1. Look for `ESC [` (0x1B followed by `[`)
2. Check for `?` (private mode)
3. Collect digits (1000, 1002, 1003, 1006)
4. Check for `h` (DECSET) or `l` (DECRESET)

**Separation of concerns:**
Phase 2 only tracks state. It doesn't:
- Translate coordinates (Phase 3)
- Forward touch events (Phase 3)
- Decide alternate vs main screen (Phase 4)
- Scroll (Phase 4)

This keeps Phase 2 focused and testable.

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope

</deferred>

---

*Phase: 02-mouse-protocol-foundation*
*Context gathered: 2026-04-18*
