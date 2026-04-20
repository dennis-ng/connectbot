---
phase: 4
slug: scroll-gesture-forwarding
status: draft
nyquist_compliant: true
wave_0_complete: false
created: 2026-04-21
---

# Phase 4 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.
> Populated from 04-RESEARCH.md §Validation Architecture. Planner fills per-task rows.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | JUnit 4.13.2 + AssertJ 3.27.7 (unit) · Robolectric 4.16.1 (only where unavoidable) · Compose UI Test (integration) |
| **Config file** | `app/build.gradle.kts` (testOptions / unitTests.isIncludeAndroidResources = true) |
| **Quick run command** | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.AltScreenParserTest" --tests "org.connectbot.service.MouseEventEncoderTest" --tests "org.connectbot.service.TerminalBridgeSendMouseWheelTest" --quiet` |
| **Full suite command** | `./gradlew :app:testOssDebugUnitTest --quiet` |
| **Estimated runtime** | ~60–90 seconds (unit suite); ~3–5 min (full including Robolectric) |

---

## Sampling Rate

- **After every task commit:** Run the subset of the quick command scoped to the files changed by that task (planner specifies per-task `<automated>` block).
- **After every plan wave:** Run the full `./gradlew :app:testOssDebugUnitTest` suite.
- **Before `/gsd-verify-work`:** Full suite green + manual smoke matrix at least partially signed off (MOUSE-02/MOUSE-05 rows required; MOUSE-06 row requires on-device).
- **Max feedback latency:** 90 seconds per task; 5 min per wave.

---

## Per-Task Verification Map

Planner fills this table when decomposing plans into tasks. Keep one row per task; ensure every phase requirement (MOUSE-02, MOUSE-05, MOUSE-06) has at least one automated or manual-smoke row.

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 04-01-01 | 01 | 1 | MOUSE-05 (alt-screen pre-req) | T-04-01 | Alt-screen flag only flips on valid DECSET; parser never mutates input bytes | unit | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.AltScreenParserTest"` | ❌ W0 | ⬜ pending |
| 04-01-02 | 01 | 1 | MOUSE-05 | T-04-01 | Relay wiring is additive; byte stream to `terminalEmulator.writeInput` is byte-identical to pre-plan behavior | unit | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.RelayAltScreenWiringTest"` | ❌ W0 | ⬜ pending |
| 04-02-01 | 02 | 1 | MOUSE-02 | T-04-02 | Wheel byte recipes match xterm spec exactly; X11 coord clamp at 223; no release byte emitted | unit | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest"` | ✅ (extend existing) | ⬜ pending |
| 04-03-01 | 03 | 2 | MOUSE-02, MOUSE-05 | T-04-03 | `sendMouseWheel` no-ops when either gate is false; emits exactly one WriteData per wheel tick when both gates pass | unit | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalBridgeSendMouseWheelTest"` | ❌ W0 | ⬜ pending |
| 04-03-02 | 03 | 2 | MOUSE-02, MOUSE-05, MOUSE-06 | T-04-04 | ConsoleScreen sibling `pointerInput` only forwards when both gates pass; main-screen scrollback remains functional (Pitfall 1) | manual (smoke matrix) | `cat app/src/test/manual/phase-04-mouse-scroll-smoke.md` + device signoff | N/A | ⬜ pending |
| 04-04-01 | 04 | 3 | MOUSE-02, MOUSE-05, MOUSE-06 | — | On-device smoke matrix signed off against tmux / vim / nano / less / bash | manual | `cat app/src/test/manual/phase-04-mouse-scroll-smoke.md` | ❌ W0 | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

*Planner expands this table as plans are decomposed; every task must have either an `<automated>` command or a Wave-0 test-stub dependency.*

---

## Wave 0 Requirements

Files the planner should commit as stubs before Wave 1 so Wave 1 has somewhere to land its assertions:

- [ ] `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` — stubs covering `@Test fun` declarations for: single-mode DECSET (1049/1047/47), DECRESET, OR-fold across modes, split-buffer resumption, irrelevant private DECSETs (cursor visibility 25, bracketed-paste 2004), byte-identical pass-through (no mutation). (MOUSE-05 pre-requisite)
- [ ] `app/src/test/java/org/connectbot/service/RelayAltScreenWiringTest.kt` — stub for "new parser is called on the same bytes as MouseSequenceParser, in the same order, without consumption" (MOUSE-05)
- [ ] Extend `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` (existing file) with stub `@Test fun encodeWheelEvent_sgr_wheelDown_exactBytes`, `..._x11_coord_clamp`, `..._disabled_returns_null`, etc. (MOUSE-02)
- [ ] `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseWheelTest.kt` — stubs for gate combinations (Disabled / Enabled + altScreen=false / Enabled + altScreen=true), log-format assertion, `transportOperations.trySend` invocation count (MOUSE-02, MOUSE-05)
- [ ] `app/src/test/manual/phase-04-mouse-scroll-smoke.md` — 10-row matrix from 04-RESEARCH.md §Manual Test Matrix (MOUSE-02, MOUSE-05, MOUSE-06 — on-device signoff)

*No new test framework installs required — JUnit 4 + AssertJ + Robolectric + Compose UI Test already present per Phase 3.*

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| ConsoleScreen sibling pointerInput gate semantics (MOUSE-02/05/06 end-to-end) | MOUSE-02, MOUSE-05, MOUSE-06 | Compose UI instrumentation test requires device/emulator; smoke matrix already covers this on physical Android device; Phase 3 precedent (tap loop) verified manually with no Compose UI test | Follow `phase-04-mouse-scroll-smoke.md` rows 1 (bash main-screen), 2 (vim alt-screen), 3 (tmux), 6 (gate negative case) |
| vim scroll-forwarding (alt-screen + `:set mouse=a`) | MOUSE-02, MOUSE-05 | Requires live remote with vim + long file; verifies end-to-end byte flow to remote app | Follow `phase-04-mouse-scroll-smoke.md` row 1 (vim) on a physical Android device against a Linux SSH host |
| tmux scroll-mode entry / pane history navigation | MOUSE-07-adjacent, success criterion 4 | tmux state machine not observable from unit tests; requires real tmux session with `set -g mouse on` | Follow `phase-04-mouse-scroll-smoke.md` row 2 (tmux + less inside tmux) |
| nano `-m` scroll paging | MOUSE-02, MOUSE-05 | nano has its own mouse protocol handling; verifies wheel bytes are accepted | Follow `phase-04-mouse-scroll-smoke.md` row 3 (nano) |
| less scroll in standard mode | MOUSE-02, MOUSE-05 | less' wheel handling varies by terminfo; verifies SGR encoding path | Follow `phase-04-mouse-scroll-smoke.md` row 4 (less) |
| bash (main screen) scrollback still works — Pitfall 1 verification | MOUSE-06 | Cannot unit-test termlib's internal GestureType.Scroll; requires running termlib 0.0.29 on device with our sibling `pointerInput` installed | Follow `phase-04-mouse-scroll-smoke.md` row 5 (bash — swipe must NOT forward + MUST show scrollback viewer) |
| bash with mouse reporting on but NO alt-screen (gate correctness) | MOUSE-02 negative case | Validates the both-gates-must-pass contract from 04-CONTEXT.md D-10 | Follow `phase-04-mouse-scroll-smoke.md` row 6 (`printf '\e[?1000h\e[?1006h'` then swipe; expect scrollback, not forwarding) |
| Natural scroll direction end-to-end | MOUSE-02 (natural direction) | "Feels natural" is subjective — unit tests can verify bytes but not UX | Follow `phase-04-mouse-scroll-smoke.md` row 7 (vim with content; compare swipe direction to content motion) |
| Rapid fling does not drop events / storm the remote | Non-functional | Timing-sensitive; emulator cannot reproduce fling velocity faithfully | Follow `phase-04-mouse-scroll-smoke.md` row 8 (vim, fast fling, observe content moves smoothly with no missed steps) |
| Cross-bridge switching (two active SSH sessions) | Non-functional — scroll state carry-over | Requires multiple live bridges simultaneously; Compose UI test can approximate but on-device confirms | Follow `phase-04-mouse-scroll-smoke.md` row 9 (connect to two hosts, swipe in host A — host B must not receive events) |
| DECSET toggle mid-drag cut-off | 04-RESEARCH.md Pitfall #5 | Requires remote app to issue `\e[?1049l` during a live drag; cannot synthesize cleanly | Follow `phase-04-mouse-scroll-smoke.md` row 10 (vim `:q` while mid-swipe; verify no stray wheel events after exit) |

---

## Validation Sign-Off

- [x] All tasks have `<automated>` verify or Wave 0 dependencies (manual-smoke is an accepted alternative per updated row 04-03-02)
- [x] Sampling continuity: no 3 consecutive tasks without automated verify
- [x] Wave 0 covers all MISSING references (5 stub files + smoke matrix after Blocker 3 removes the Compose UI test)
- [x] No watch-mode flags (Gradle unit-test invocations are one-shot)
- [x] Feedback latency < 90s (unit subset) / 5min (full suite)
- [x] `nyquist_compliant: true` set in frontmatter
- [ ] Manual smoke matrix signed off for MOUSE-02/05/06 rows before `/gsd-verify-work` (still pending — execution-time gate)

**Approval:** planning-complete 2026-04-21 — execution-time sign-off pending manual smoke matrix
