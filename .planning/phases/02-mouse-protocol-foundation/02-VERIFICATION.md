---
phase: 02-mouse-protocol-foundation
verified: 2026-04-18T00:00:00Z
status: passed
score: 3/3 must-haves verified
overrides_applied: 0
---

# Phase 2: Mouse Protocol Foundation Verification Report

**Phase Goal:** ConnectBot tracks whether the remote application has enabled mouse reporting and which encoding it requests.
**Verified:** 2026-04-18
**Status:** passed
**Re-verification:** No — initial verification

## Goal Achievement

### Observable Truths (from ROADMAP Success Criteria)

| # | Truth | Status | Evidence |
|---|-------|--------|----------|
| 1 | When a remote application sends DECSET 1000/1002/1003 escape sequences, ConnectBot records that mouse reporting is active | PASS | `MouseSequenceParser.kt:122-138` `applyDecset()` matches modes 1000/1002/1003 and flips `legacyActive = true`; `emitCurrentState()` at `MouseSequenceParser.kt:158-168` emits `Enabled(X11_NORMAL)`. Relay at `Relay.kt:56-58` forwards callback to `bridge.updateMouseReportingState(newState)` which mutates `_mouseReportingState` at `TerminalBridge.kt:1058-1060`. Test coverage: `MouseSequenceParserTest` tests `DECSET 1000 transitions to Enabled X11_NORMAL`, `DECSET 1002 transitions to Enabled X11_NORMAL`, `DECSET 1003 transitions to Enabled X11_NORMAL` — all passing. |
| 2 | When the remote application sends DECRESET to disable mouse reporting, ConnectBot stops tracking mouse state | PASS | `MouseSequenceParser.kt:113-120` dispatches on `'l'` final byte to `applyDecreset()` at `MouseSequenceParser.kt:140-156`, which flips the flag off; when both `sgrActive` and `legacyActive` are cleared, `emitCurrentState()` returns `MouseReportingState.Disabled` at `MouseSequenceParser.kt:162`. Test coverage: `DECRESET 1000 disables reporting after DECSET 1000`, `DECRESET combined 1000 and 1006 disables reporting`, `DECRESET 1006 after enabling both downgrades to X11_NORMAL` — all passing. |
| 3 | ConnectBot distinguishes between SGR extended encoding (DECSET 1006) and legacy X11 normal encoding and records which the remote app requested | PASS | `MouseSequenceParser.kt:131-134` tracks DECSET 1006 via distinct `sgrActive` flag separate from `legacyActive`. `emitCurrentState()` at `MouseSequenceParser.kt:159-163` gives SGR precedence when both are active, with the tri-state precedence: `sgrActive → SGR_EXTENDED`, else `legacyActive → X11_NORMAL`, else `Disabled`. Type-safety enforced by sealed `MouseReportingState` + `MouseEncodingFormat` enum at `MouseReportingState.kt:23-42`. Test coverage: `DECSET 1006 transitions to Enabled SGR_EXTENDED`, `DECSET 1000 then 1006 upgrades X11 to SGR`, `DECSET combined 1000 and 1006 in one sequence yields SGR` — all passing. |

**Score:** 3/3 truths verified

### Required Artifacts

| Artifact | Expected | Status | Details |
|----------|----------|--------|---------|
| `app/src/main/java/org/connectbot/service/MouseReportingState.kt` | Sealed class + encoding enum | PASS | Exists, 43 lines. Contains `sealed class MouseReportingState` with `object Disabled` and `data class Enabled(val encoding: MouseEncodingFormat)`. `enum class MouseEncodingFormat` has `X11_NORMAL`, `SGR_EXTENDED`. Package matches `org.connectbot.service`. |
| `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` | Stateful DECSET/DECRESET parser | PASS | Exists, 210 lines. Contains `class MouseSequenceParser(private val onStateChange: (MouseReportingState) -> Unit)`. Implements 5-phase state machine (`NORMAL`, `AFTER_ESC`, `AFTER_CSI`, `IN_PRIVATE`, `IN_PUBLIC`). Modes 1000/1002/1003/1006 handled. Cross-call state preserved via fields `phase`, `paramBuffer`, `legacyActive`, `sgrActive`, `lastEmitted`. |
| `app/src/main/java/org/connectbot/service/TerminalBridge.kt` | StateFlow + internal setter | PASS | `_mouseReportingState` declared `TerminalBridge.kt:169-170` as `MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)`. Public `val mouseReportingState: StateFlow<MouseReportingState>` at line 177-178. `internal fun updateMouseReportingState(state: MouseReportingState)` at lines 1058-1060. |
| `app/src/main/java/org/connectbot/service/Relay.kt` | Parser wiring | PASS | `private val mouseSequenceParser = MouseSequenceParser { newState -> bridge.updateMouseReportingState(newState) }` at `Relay.kt:56-58`. Call site `mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)` at `Relay.kt:135`, positioned AFTER `transport.read()` (line 123) and BEFORE `terminalEmulator.writeInput()` (line 152/163). Parser invocation is guarded by `if (bytesRead > 0)`. |
| `app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt` | Unit tests for types | PASS | Exists, 6 `@Test` methods. All pass (JUnit XML confirms `tests="6" failures="0" errors="0"`). |
| `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` | Unit tests for parser | PASS | Exists, 19 `@Test` methods. All pass (JUnit XML confirms `tests="19" failures="0" errors="0"`). Covers every DECSET mode (1000/1002/1003/1006), combined params, DECRESET of each, split across parse() calls, ESC split, plain text, non-DECSET escapes, non-private CSIs, unrelated private modes, interleaved output, redundancy dedup, offset/length bounds. |

### Key Link Verification

| From | To | Via | Status | Details |
|------|-----|-----|--------|---------|
| `Relay.kt` | `MouseSequenceParser.kt` | `mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)` | WIRED | `Relay.kt:135` inside `start()` read loop. Called on every new chunk of bytes read from transport with `bytesRead > 0` guard. |
| `Relay.kt` | `TerminalBridge.kt` | `bridge.updateMouseReportingState(newState)` | WIRED | `Relay.kt:57` inside parser constructor lambda. Parser callback chain: parser detects DECSET/DECRESET → emits new `MouseReportingState` → lambda invokes `bridge.updateMouseReportingState` → mutates `_mouseReportingState.value`. |
| `TerminalBridge.kt` | `MouseReportingState.kt` | `MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)` | WIRED | `TerminalBridge.kt:169-170`. Field is non-nullable, initialised to `Disabled`. Public `StateFlow` exposure at lines 177-178 via `asStateFlow()`. |

### Data-Flow Trace (Level 4)

| Artifact | Data Variable | Source | Produces Real Data | Status |
|----------|--------------|--------|-------------------|--------|
| `TerminalBridge.mouseReportingState` | `_mouseReportingState.value` | `Relay.mouseSequenceParser` parses bytes from `transport.read(sourceBuffer.array(), offset, length)` → `bridge.updateMouseReportingState(newState)` | YES — live bytes from transport drive the flow; parser tested to produce distinct states for every protocol case | FLOWING |

Phase 2 does not yet have downstream consumers (Phase 3/4 will subscribe). The data flow from remote terminal bytes → parser → Bridge StateFlow is end-to-end live. The only pure "observer" at this stage is the test suite, which exercises the write side directly.

### Behavioral Spot-Checks

| Behavior | Command | Result | Status |
|----------|---------|--------|--------|
| Service unit test suite passes | `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.*"` | BUILD SUCCESSFUL; 34/34 tests pass (BackupFilterTest 9/9, MouseReportingStateTest 6/6, MouseSequenceParserTest 19/19); JUnit XML confirms `failures="0" errors="0"` for every suite | PASS |
| Parser is observational (no mutation of buffer) | Read `MouseSequenceParser.parse()` body — only `buffer[i].toInt() and 0xFF` reads; no writes to `buffer` | No mutation call sites found; parser only reads. `isParamByte`/`isFinalByte` take `Int`, not `Byte`, ruling out accidental writes | PASS |
| Parser runs BEFORE emulator pipeline | `Relay.kt:135` `mouseSequenceParser.parse(...)` precedes `sourceBuffer.flip()` at line 141 and `terminalEmulator.writeInput(...)` at line 152/163 | Ordering confirmed by line numbers; comment at lines 131-133 documents the intent | PASS |

### Requirements Coverage

| Requirement | Source Plan | Description | Status | Evidence |
|-------------|-------------|-------------|--------|----------|
| MOUSE-03 | 02-01-PLAN, 02-02-PLAN | Mouse events are only sent when the remote application has enabled mouse reporting (DECSET 1000/1002/1003 state tracking) | SATISFIED (state tracking side) | State flipping verified end-to-end: parser detects DECSET/DECRESET, updates `_mouseReportingState`, exposed as `StateFlow` for Phase 3/4 gating. The "only sent when enabled" guarding is a Phase 3 concern — Phase 2 delivers the state contract that Phase 3/4 will read. |
| MOUSE-04 | 02-01-PLAN, 02-02-PLAN | Both SGR extended encoding (DECSET 1006) and legacy X11 normal encoding (DECSET 1000) are supported based on what the remote app requests | SATISFIED | `MouseEncodingFormat` enum (`X11_NORMAL`, `SGR_EXTENDED`) plus sealed-class wrapper record which encoding is active. Parser gives SGR precedence when both are active; DECRESET 1006 correctly downgrades to `X11_NORMAL` while any legacy mode remains enabled — verified by `DECRESET 1006 after enabling both downgrades to X11_NORMAL` test. |

No ORPHANED requirements: REQUIREMENTS.md maps MOUSE-03, MOUSE-04 → Phase 2 only, and both appear in plans' `requirements:` fields.

### Anti-Patterns Found

None. `grep -nE "TODO|FIXME|XXX|HACK|PLACEHOLDER|placeholder|not yet implemented"` over `MouseReportingState.kt`, `MouseSequenceParser.kt` (and the Phase 2 additions to `TerminalBridge.kt` / `Relay.kt`) returned no matches. No stub patterns, no empty implementations, no console-log-only handlers.

### Human Verification Required

None. The phase is state-tracking-only: the write side is the remote application and Phase 3/4 are the read side. There is no user-visible UI in Phase 2 — the goal is exclusively a `StateFlow` contract + parser pipeline, both of which are programmatically verifiable via the 34 passing unit tests and the code-level inspection above.

### Gaps Summary

No gaps. Every ROADMAP success criterion is traceable to concrete parser logic, a Relay call site, a Bridge StateFlow, and at least one passing JUnit test. The parser is additively integrated: the path from `transport.read` to `terminalEmulator.writeInput` is byte-identical to pre-Phase-2 behaviour, satisfying the non-regression constraint on the existing termlib-driven emulator pipeline.

---

*Verified: 2026-04-18*
*Verifier: Claude (gsd-verifier)*
