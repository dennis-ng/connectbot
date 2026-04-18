---
phase: 3
slug: touch-click-forwarding
status: draft
nyquist_compliant: false
wave_0_complete: false
created: 2026-04-18
---

# Phase 3 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | JUnit 4.13.2 + AssertJ 3.27.7 + Mockito 5.23.0 / mockito-kotlin 6.3.0 (Robolectric 4.16.1 only if needed for `Paint` path) |
| **Config file** | `app/build.gradle.kts` (test deps already declared) |
| **Quick run command** | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest" --tests "org.connectbot.service.TerminalCellMetricsTest" --tests "org.connectbot.service.TerminalBridgeSendMouseClickTest"` |
| **Full suite command** | `./gradlew :app:testOssDebugUnitTest` |
| **Estimated runtime** | ~10–15 s quick / full suite ~45–90 s on warm daemon (post Phase 2 JDK+SDK amortisation) |

---

## Sampling Rate

- **After every task commit:** Run quick-run command (targets only new/touched Phase 3 test classes).
- **After every plan wave:** Run full suite command.
- **Before `/gsd-verify-work`:** Full suite green + manual smoke test matrix (§Manual-Only Verifications) completed for MOUSE-07 apps.
- **Max feedback latency:** 15 s (quick run).

---

## Per-Task Verification Map

*Populated by planner during PLAN.md creation. Each PLAN.md task maps to a row below.*

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 03-01-01 | 01 | 1 | MOUSE-01 | — | Encoder emits spec-compliant bytes; coord clamp prevents overflow | unit | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest"` | ❌ W0 | ⬜ pending |
| 03-01-02 | 01 | 1 | MOUSE-01 | — | pixelToCell produces correct row/col from local Compose Offset | unit (pure-JVM) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalCellMetricsTest"` | ❌ W0 | ⬜ pending |
| 03-02-01 | 02 | 2 | MOUSE-01 | — | sendMouseClick emits WriteData when Enabled, nothing when Disabled | unit (mock transport) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalBridgeSendMouseClickTest"` | ❌ W0 | ⬜ pending |
| 03-03-01 | 03 | 3 | MOUSE-01, MOUSE-07 | — | Outer pointerInput routes confirmed taps into bridge; long-press still reaches termlib selection | manual smoke | see §Manual-Only Verifications | n/a | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky. Planner refines the table per actual task IDs.*

---

## Wave 0 Requirements

- [ ] `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` — stubs for MOUSE-01 (X11 NORMAL + SGR EXTENDED, press + release, edge coords (1,1), (80,24), (100,100), (223,223), overflow (224,50) clamp)
- [ ] `app/src/test/java/org/connectbot/service/TerminalCellMetricsTest.kt` — stubs for `pixelToCell` pure math; Robolectric or injected-lambda path for `computeCellMetrics`
- [ ] `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseClickTest.kt` — stubs for state gate + transport emission. **Blocker:** `transportOperations` is `private`; planner must pick one of:
  - (a) Add `@VisibleForTesting internal` accessor on bridge
  - (b) Use a fake `AbsTransport` that records writes (requires TransportFactory wiring in test)
  - (c) Add `internal fun observeWritesForTest(): Flow<ByteArray>` shim
- [ ] `app/src/test/manual/phase-03-mouse-click-smoke.md` — MOUSE-07 compatibility matrix + Pitfall 1 regression checks
- Existing test deps already present in `app/build.gradle.kts` — no new gradle deps needed

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| tmux pane / window switching via tap | MOUSE-07 | Requires live remote tmux session; app compat not automatable | 1. Connect to any Linux host over SSH. 2. `tmux new`, `Ctrl-b "` to split, `Ctrl-b c` for a new window. 3. Tap the other pane → cursor focus moves. 4. Tap a window name on the status bar → switches window. |
| vim cursor positioning via tap | MOUSE-07 | Live vim session required | 1. SSH, run `vim somefile.txt`. 2. Type `:set mouse=a`, open any buffer. 3. Tap mid-buffer → cursor lands where tapped. |
| nano cursor placement via tap | MOUSE-07 | Live nano session required | 1. SSH, run `nano -m somefile.txt` (the `-m` flag enables mouse). 2. Tap middle of a line → cursor positions at tap. |
| mc panel navigation via tap | MOUSE-07 | Live mc session required | 1. SSH, run `mc`. 2. Tap any file row in a panel → file highlights. |
| Regression: plain-bash tap still shows soft keyboard | existing UX | Verifies D-02 gate (Disabled path unchanged) | 1. SSH to any host, stay at bash prompt (no DECSET 1000 sent). 2. Tap the terminal → soft keyboard appears. 3. Verify no garbage bytes in prompt (no `^[[M ...`). |
| State flip mid-session: vim → quit → bash | D-02 gate | Verifies live state transitions | 1. SSH, run `vim`, tap (cursor moves). 2. `:q!`. 3. At bash prompt, tap (keyboard shows, no bytes). |
| Regression: long-press triggers termlib selection | Pitfall 1 / D-03 | Verifies outer pointerInput doesn't swallow long-press | 1. At plain bash prompt, long-press on output. 2. Termlib selection magnifier + handles appear. 3. Repeat with mouse reporting enabled (e.g., inside vim with `:set mouse=a`) — long-press should still reach termlib. |
| Zoom-then-tap known limitation | flagged, not blocking | Documented limitation | 1. Pinch-zoom into terminal. 2. Tap — may misalign. Document the behavior; not in MOUSE-01 acceptance criteria. |

---

## Validation Sign-Off

- [ ] All tasks have `<automated>` verify or Wave 0 dependencies
- [ ] Sampling continuity: no 3 consecutive tasks without automated verify
- [ ] Wave 0 covers all MISSING references
- [ ] No watch-mode flags
- [ ] Feedback latency < 15 s (quick) / 90 s (full)
- [ ] `nyquist_compliant: true` set in frontmatter (after planner populates Per-Task map)

**Approval:** pending
