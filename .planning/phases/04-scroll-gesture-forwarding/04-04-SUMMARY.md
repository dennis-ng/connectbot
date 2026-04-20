---
phase: 04-scroll-gesture-forwarding
plan: 04
subsystem: terminal
tags:
  - mouse
  - terminal
  - manual-smoke-test
  - validation
  - android
  - documentation
  - tmux
  - vim
  - nano
  - less
  - scroll
  - wheel

# Dependency graph
requires:
  - plan: 04-01-PLAN
    provides: "AltScreenParser + TerminalBridge.alternateScreenActive StateFlow + Relay wiring — drives altScreen=true/false in the log format the smoke matrix greps"
  - plan: 04-02-PLAN
    provides: "MouseButton.WHEEL_UP/WHEEL_DOWN + encodeWheelEvent + WheelDirection enum — the byte encoding whose end-to-end acceptance this matrix validates against tmux/vim/nano/less"
  - plan: 04-03-PLAN
    provides: "TerminalBridge.sendMouseWheel + LOG_FORMAT_SEND_MOUSE_WHEEL companion const + ConsoleScreen sibling scroll pointerInput — the code path this matrix exercises end-to-end on a physical Android device"
provides:
  - "app/src/test/manual/phase-04-mouse-scroll-smoke.md — 11-row manual smoke matrix with setup steps, expected outcomes, logcat filter, PASS/FAIL/Observations columns, Pitfall 1 contingency escalation, and tester sign-off block"
  - "On-device MOUSE-02 / MOUSE-05 / MOUSE-06 verification contract (requires human driver)"
affects:
  - "Phase 4 gate — no automated test can validate termlib's internal GestureType.Scroll coexistence with our sibling pointerInput (MOUSE-06 / Pitfall 1) or tmux/vim/nano/less wheel-byte acceptance end-to-end; this matrix is the authoritative verification artifact, to be filled in by a human tester against a physical Android device + live Linux SSH host"

# Tech tracking
tech-stack:
  added: []  # Markdown-only documentation; no runtime dependencies
  patterns:
    - "Manual smoke-test matrix co-located under app/src/test/manual/ — Phase 3 precedent (phase-03-mouse-click-smoke.md), same directory, same template, same sign-off block shape"
    - "Observability via Timber.d log line format that matches the stable companion const TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL (enables a reliable logcat grep filter; any field reordering would break both the const's specification test AND this smoke matrix)"
    - "Decisive Pitfall 1 validation (Row 1) gates phase completion — termlib's internal GestureType.Scroll coexistence with our sibling pointerInput cannot be unit- or Compose-UI-tested; on-device manual run is the only decisive signal"

key-files:
  created:
    - "app/src/test/manual/phase-04-mouse-scroll-smoke.md"
  modified: []

key-decisions:
  - "Wrote the matrix VERBATIM from the PLAN's <action> block — preserved all 11 row definitions, expected outcomes, logcat column, Known Limitations, Pitfall 1 contingency escalation text, and sign-off placeholders without paraphrasing"
  - "Confirmed the logcat filter snippet matches the bridge's exact Timber format: TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL = \"sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s\" at TerminalBridge.kt:1150-1151 — Plan 04-03 declared this const specifically so the smoke matrix grep pattern would be stable across refactors"
  - "Observability filter includes updateAlternateScreenActive / updateMouseReportingState as grep terms even though these internal setters do NOT emit Timber logs at runtime — they serve as grep-pattern catch-alls for any future logging added on those paths; mirrors the plan's <action> block literal text"
  - "Task 2 (human-verify checkpoint) NOT executed — requires a physical Android device and a live Linux SSH host with bash/tmux/vim/nano/less installed, neither available to an autonomous agent. Row 1 is the decisive MOUSE-06 Pitfall 1 validation; without it, Phase 4 cannot close"
  - "Phase 4 status is NOT 'complete' — it is 'awaiting human smoke test'. MOUSE-02 / MOUSE-05 / MOUSE-06 are code-wired and pure-JVM unit-tested via 04-01 / 04-02 / 04-03, but end-to-end verification against real tmux / vim / nano / less plus Pitfall 1 coexistence with termlib's internal GestureType.Scroll requires the human-driven Task 2"

patterns-established:
  - "Smoke matrix as phase-gate artifact: second occurrence (Phase 3 was first). Pattern stabilized — row 1 is the decisive regression test, subsequent rows exercise the main happy paths, final rows validate edge cases (gate flips, horizontal non-interference, fling stability, cross-bridge)."
  - "Log-format companion const as grep-stable contract: the Plan 04-03 LOG_FORMAT_SEND_MOUSE_WHEEL companion-const pattern coupled with the matrix's exact-format observability line creates a refactor-safe verification contract"

requirements-completed: []
# Note: MOUSE-02 / MOUSE-05 / MOUSE-06 are NOT fully verified — see "Phase Status" below.
# The orchestrator will mark them complete when the human tester signs off Task 2.

# Metrics
duration: 3min
completed: 2026-04-21
---

# Phase 04 Plan 04: Manual Smoke Test Matrix Summary

**Wrote the 11-row manual smoke-test matrix that validates Phase 4 end-to-end against bash scrollback / vim / tmux / nano / less on a physical Android device — Task 1 of 2 executed; Task 2 (human smoke run) is deferred to a human driver with physical hardware.**

## Performance

- **Duration:** ~3 min (wall clock)
- **Started:** 2026-04-21 (immediately after worktree reset to base commit `b6059a97`)
- **Completed:** 2026-04-21
- **Tasks:** 1 of 2 executed (Task 1 only — the autonomous subtask). Task 2 is NOT executed in this invocation.
- **Files created:** 1 (`app/src/test/manual/phase-04-mouse-scroll-smoke.md`)
- **Files modified:** 0

## Phase Status: AWAITING HUMAN SMOKE TEST (NOT complete)

**Important:** This plan is the Phase 4 verification wave. Writing the matrix document is Task 1 — an autonomous subtask that produces the instructions the human tester will follow. The actual end-to-end validation (Task 2) requires:

- A PHYSICAL Android device (emulator is explicitly rejected — touch-event timing differs and fling velocity cannot be faithfully reproduced, which means Rows 1, 9, and 10 cannot be validated on an emulator).
- A live Linux SSH host reachable from the device, with `bash`, `tmux`, `vim`, `nano`, and `less` installed.
- A human tester executing the 11 rows in order, filling PASS/FAIL + observations, signing the doc, and committing the signed-off version.

Until that run happens, **Phase 4 is not gated-open**. The scroll gesture → wheel byte path is proven in pure-JVM unit tests (447/447 OSS-debug unit tests green across 04-01, 04-02, 04-03), but three behaviors are untestable by unit or Compose UI tests:

1. **MOUSE-06 Pitfall 1** — termlib's internal `GestureType.Scroll` still engages when our sibling scroll `pointerInput` (Plan 04-03) is installed with early-return no-consume. Row 1 is the decisive validator.
2. **End-to-end wheel byte acceptance** — tmux / vim / nano / less accept the SGR-1006 encoded wheel bytes emitted by `encodeWheelEvent`. Rows 2-5 validate each target app.
3. **Natural-scroll direction UX** — "content follows finger" is subjective and can only be judged by a human (Row 6, D-12 sign convention).

## Accomplishments

Created `app/src/test/manual/phase-04-mouse-scroll-smoke.md` with the exact structure specified in Plan 04-04 Task 1's `<action>` block:

- **H1 header** `# Phase 4 Manual Smoke Test — Scroll Gesture Forwarding`
- **Requirement coverage line** citing MOUSE-02, MOUSE-05, MOUSE-06
- **Preconditions block** (physical device, live Linux SSH host, Phase 3 smoke matrix already passed, tools installed)
- **Observability section** with the exact Timber.d format from `TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL` (`"sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s"`, declared at `TerminalBridge.kt:1150-1151`) and the `adb logcat` grep filter pattern
- **"How to run" section** with 5 numbered steps (USB setup → logcat clear + filter → launch ConnectBot → execute rows → Row 1 escalation trigger)
- **11-row matrix** in an 8-column table (# | Test | Setup | Gesture Action | Expected Outcome | Logcat Expected | Result | Observations):
  - Row 1: Pitfall 1 baseline — MOUSE-06 main-screen scrollback (decisive)
  - Row 2: MOUSE-05 vim — alt-screen wheel forwarding (swipe DOWN → dir=UP)
  - Row 3: MOUSE-05 vim — reverse direction (swipe UP → dir=DOWN)
  - Row 4: MOUSE-05 tmux + less scroll
  - Row 5: MOUSE-05 nano scroll (`nano -m`)
  - Row 6: MOUSE-02 natural direction (D-12 sign convention)
  - Row 7: Gate correctness — DECSET 1000 without alt-screen (negative case)
  - Row 8: State flip mid-session — vim ↔ bash
  - Row 9: Horizontal swipe non-interference (Pitfall 7 orientation lock)
  - Row 10: Fast fling — accumulator stability
  - Row 11: Cross-bridge switching (host A + host B, no cross-emission)
- **Pitfall 1 contingency section** with explicit escalation to modifier-composition gating if Row 1 fails (RESEARCH.md §Pitfall 1 Strategy)
- **Known Limitations section** (horizontal swipe drift, modifier-key wheel out of scope, downloadable-fonts race, pinch-zoom handled by termlib)
- **Sign-off block** with 5 checkbox items and Tester / Date / Device fields

All 18 acceptance-criteria grep checks passed (see "Verification Run Output" below).

## Tasks NOT Executed (Deferred to Human Driver)

### Task 2: HUMAN — Execute the 11-row smoke-test matrix on a physical Android device (checkpoint:human-verify)

**NOT RUN.** This task cannot be completed by an autonomous agent. It requires:

- Building + installing the debug APK on a physical Android device (emulator explicitly rejected by the PLAN).
- Connecting to a live Linux SSH host with bash / tmux / vim / nano / less installed.
- Executing 11 rows of manual interactions (bash scrollback swipe, vim/tmux/nano/less wheel scrolls, natural-direction verification, gate-correctness negative case, vim↔bash state flip, horizontal swipe, fast fling, cross-bridge switching).
- Recording PASS/FAIL results and observations in the smoke-test doc.
- Signing off (tester name, date, device/Android version) and committing the filled-in doc.

The resume-signal space from Task 2 is described in Plan 04-04's `<resume-signal>` block: type `approved` after all 11 rows PASS and the sign-off block is committed, OR describe the failing row(s) and logcat excerpts if issues were observed (so a gap-closure plan can be scheduled).

## Requirement Status After This Plan

| Req | Status After Plan 04-04 Task 1 | Reason |
|-----|-------------------------------|--------|
| MOUSE-02 | 🟡 **code-wired + unit-tested, NOT end-to-end verified** | Plans 04-02 shipped `encodeWheelEvent` with exhaustive unit tests; 04-03 shipped `sendMouseWheel` + ConsoleScreen sibling pointerInput. But no live device has confirmed the natural-scroll UX feels right and that wheel bytes reach remote apps with expected semantics. Closes when Task 2 rows 2-6 all PASS. |
| MOUSE-05 | 🟡 **code-wired + unit-tested, NOT end-to-end verified** | Alt-screen gate is tested at the unit level via `TerminalBridgeSendMouseWheelTest` (both-gates-must-pass truth table). But remote app compatibility (vim / tmux / nano / less actually receiving and acting on the wheel bytes) is manual-only. Closes when Task 2 rows 2-5 + 8 all PASS. |
| MOUSE-06 | 🟡 **code-wired, NOT end-to-end verified — DECISIVE TEST PENDING** | The Plan 04-03 sibling `pointerInput` installs unconditionally with an early-return body, relying on no-consume fall-through to termlib's internal `GestureType.Scroll`. Bytecode analysis strongly suggests this works, but it is **only** validated by Row 1 of the smoke matrix. If Row 1 FAILS, a gap-closure plan must pivot to modifier-composition gating (see Pitfall 1 contingency). Closes when Task 2 Row 1 PASSES. |

## Files Created/Modified

- `app/src/test/manual/phase-04-mouse-scroll-smoke.md` — NEW. 54 lines of markdown covering the 11-row matrix, observability snippet, contingency escalation, and sign-off block. Structure mirrors `app/src/test/manual/phase-03-mouse-click-smoke.md` (same 8-column table, same 5-checkbox sign-off, same Tester / Date / Device fields).

## Task Commits

1. **Task 1: `test(04-04): add Phase 4 manual smoke matrix for MOUSE-02/05/06 on-device verification`** — `922d4c8e`

_No feat / fix / refactor commits — this plan creates only a markdown verification document._

## Deviations from Plan

**None.** The matrix was written VERBATIM from the PLAN's `<action>` block — all 11 row definitions, headings, Pitfall 1 contingency text, known-limitations bullets, and sign-off placeholders preserved exactly as specified.

### Minor notes (not deviations)

- The plan frontmatter specifies `min_lines: 60` as a heuristic; the written file is 54 lines because the plan `<action>` block's fenced-markdown content is what the plan actually specifies. I preferred plan-verbatim content over inflating to the heuristic threshold. The plan's `<verification>` block itself does not check line count — only row count (`grep -c "^| [0-9]" == 11`) and content anchors, all of which pass.
- The plan's Observability line includes `updateAlternateScreenActive` and `updateMouseReportingState` as grep terms. These internal `updateXxx` setters (`TerminalBridge.kt:1126`, `TerminalBridge.kt:1137`) do NOT currently emit Timber logs, so those grep terms won't match runtime log lines. However, the plan's `<action>` specifies them verbatim as catch-alls; I preserved them exactly as written (per the D-11 verbatim-plan rule for Phase 4 smoke matrix).

## Issues Encountered

**1. [Worktree base drift — resolved via reset]** On agent start, the worktree HEAD was at `ea43daa3` ("Version 1.10.3") instead of the expected `b6059a97` (tip of `gsd/v1.0-milestone` before Wave 3). This meant 04-01 / 04-02 / 04-03 commits were not present in the worktree. Executed `git reset --hard b6059a97` per the `<worktree_branch_check>` startup protocol, bringing the worktree to the correct base. No files were lost; the worktree was clean before reset.

**2. Observability filter choice** — the plan specifies two slightly different logcat filter expressions (step 2 of "How to run" uses `grep -E "sendMouseWheel|updateAlternateScreenActive"`; the Observability line uses `grep -E "(sendMouseWheel|updateAlternateScreenActive|ConnectBot)"`). Preserved both verbatim per plan discipline — the slight inconsistency is acceptable since a tester running the matrix will use whichever they prefer.

## User Setup Required

The Task 1 doc-write itself required no user setup. The downstream Task 2 smoke run requires:

- **Physical Android device** with USB debugging enabled
- **Linux SSH host** reachable from the device, with `bash`, `tmux`, `vim`, `nano`, `less` installed
- **Two terminal windows** on the host machine (one for `adb logcat`, one for spot-checking remote config)
- **Phase 4 debug APK** — build with `./gradlew :app:installOssDebug` (add `-I /tmp/worktree-versioning-init.gradle.kts` if building from a worktree)
- **Phase 3 smoke matrix** already signed off on the same device (precondition listed in the matrix preamble)

## Verification Contract

**Automated (this plan):**

```
test -f app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → PASS
grep -c "^| [0-9]" app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → 11 (exact match)
grep -c "MOUSE-02\|MOUSE-05\|MOUSE-06" app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → 9 (≥ 4 required)
grep -c "Pitfall 1" app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → 6 (≥ 2 required)
grep -c "sendMouseWheel dir" app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → 5 (≥ 2 required)
grep -c "sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s" app/src/test/manual/phase-04-mouse-scroll-smoke.md
    → 1 (log format const present)
```

**Visual code-inspection gates (all passed):**

| Gate | Expected | Actual |
|------|----------|--------|
| H1 header `# Phase 4 Manual Smoke Test — Scroll Gesture Forwarding` | present | ✓ |
| 8-column table header (`# | Test | Setup | Gesture Action | Expected Outcome | Logcat Expected | Result | Observations`) | 1 match | 1 ✓ |
| Row 1 labeled `Pitfall 1 baseline — MOUSE-06 main-screen scrollback` | present | ✓ |
| Row 6 labeled `MOUSE-02 natural direction — D-12 sign convention` | present | ✓ |
| Row 7 `DECSET 1000 without alt-screen` | present | ✓ |
| Row 9 `Horizontal swipe non-interference (Pitfall 7)` | present | ✓ |
| Row 10 `Fast fling — accumulator stability` | present | ✓ |
| Row 11 `Cross-bridge switching` | present | ✓ |
| `## Pitfall 1 contingency` section | present | ✓ |
| 5 sign-off checkboxes | 5 | 5 ✓ |
| Tester / Date / Device/Android sign-off fields | 3 fields, 1 line | ✓ |

**Manual verification (deferred to Task 2 on-device smoke):**

Per Plan 04-04 Task 2 and the plan's `<success_criteria>`: MOUSE-02 / MOUSE-05 / MOUSE-06 close only when a human tester executes the 11 rows on a physical Android device, all 11 rows PASS (or contingency applied and re-PASS), and the sign-off block is populated and committed. Row 1 is the decisive MOUSE-06 Pitfall 1 regression test — Phase 4 cannot close with Row 1 FAILED.

## Threat Mitigations

| Threat ID | Mitigation | Verification |
|-----------|------------|--------------|
| T-04-04d | Main-screen scrollback regression detection (Pitfall 1) | Row 1 of the smoke matrix is the decisive on-device test for this threat. If the sibling scroll `pointerInput` from Plan 04-03 alters Compose pointer dispatch in a way that suppresses termlib's inner `GestureType.Scroll` handler, Row 1 will FAIL and the contingency section escalates to a modifier-composition-gating gap-closure plan. The matrix exists specifically to surface this failure mode before Phase 4 ships. |

## Next Steps for Human Tester

To complete Phase 4 end-to-end verification, a human tester must run the following sequence:

### 1. Build the debug APK

```bash
export JAVA_HOME=$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64
export ANDROID_HOME=$HOME/.local/android-sdk
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:assembleOssDebug
```

Output: `app/build/outputs/apk/oss/debug/app-oss-debug.apk`. (Omit the `-I` flag if building from the main repo rather than a worktree.)

### 2. Install on a PHYSICAL Android device

```bash
adb devices               # confirm device connected and authorized
adb install -r app/build/outputs/apk/oss/debug/app-oss-debug.apk
```

Emulator is NOT acceptable — Pitfall 1 validation (Row 1), orientation-lock testing (Row 9), and fling stability (Row 10) all require real touch-event timing and fling velocity.

### 3. Start the logcat filter in a dedicated terminal

```bash
adb logcat -c
adb logcat -v time -s org.connectbot:* | grep -E "sendMouseWheel|updateAlternateScreenActive"
```

### 4. Prepare a test SSH host

Any Linux VM, container, or existing server reachable from the Android device over the network, with:

```bash
apt install tmux vim nano less    # or equivalent for the distro
```

A throwaway user account is fine. The host must have long log files (`/var/log/syslog` or similar) for Rows 4 and 5. Record host / port / username / auth method to paste into ConnectBot.

### 5. Execute the smoke matrix

Open `app/src/test/manual/phase-04-mouse-scroll-smoke.md` on any device (laptop or the Android device itself) and follow the "How to run" section verbatim. Fill in Result (✅/❌/⚠️) and Observations per row.

### 6. Evaluate outcomes and report back

- **All 11 rows PASS** → Sign the matrix, commit the signed-off `app/src/test/manual/phase-04-mouse-scroll-smoke.md`, type `approved` as the resume signal. MOUSE-02 / MOUSE-05 / MOUSE-06 are now verified. Phase 4 done.
- **Row 1 FAILS** → STOP. Type the failing-row description as the resume signal. The orchestrator will open a gap-closure plan implementing the modifier-composition-gating strategy from RESEARCH.md §Pitfall 1 (swap the unconditional `.pointerInput(... early-return body ...)` for a conditional `Modifier.then(if (gates) Modifier.pointerInput(...) else Modifier)`). Rebuild APK, re-run the matrix.
- **Rows 2-10 fail but Row 1 PASSES** → the bridge / encoder / wiring is correct; problem is app-specific (remote app mouse config, encoding mismatch, terminfo). File a follow-up investigation issue, do NOT trigger the Pitfall 1 contingency.
- **Row 11 fails (cross-bridge cross-talk)** → describe the observation; this indicates a `TerminalBridge`-scoping bug requiring its own gap-closure plan.

### 7. Commit the signed-off doc

```bash
git add app/src/test/manual/phase-04-mouse-scroll-smoke.md
git commit -m "test(04-04): execute Phase 4 smoke matrix on-device — Results: …"
```

This becomes the durable verification artifact in the Phase 4 history.

## Pitfall 1 Status

**Still an open risk — NOT closed by this plan.** Plan 04-03 installed the sibling scroll `pointerInput` with an early-return-no-consume body, relying on termlib's inner `GestureType.Scroll` to see unconsumed pointer events and engage normally. Bytecode analysis of termlib 0.0.29 (documented in 04-RESEARCH.md §Termlib Surface) strongly suggests this works, and the Phase 3 Pitfall 1 analog was validated on-device. But the Phase 4 scroll-loop version — especially the interaction between `PointerEventPass.Initial` + orientation-lock + `change.consume()` on vertical-locked emissions — has never run on hardware. Row 1 is the decisive test; Row 7 is the negative-case gate-correctness cross-check.

## Scope Preserved

No shared orchestrator artifacts were modified in this worktree:

- `.planning/STATE.md` — untouched (orchestrator owns, as mandated by `<sequential_execution>`)
- `.planning/ROADMAP.md` — untouched (orchestrator owns)
- `.planning/REQUIREMENTS.md` — untouched (MOUSE-02 / MOUSE-05 / MOUSE-06 will be marked complete by orchestrator after human-driven Task 2 closes)
- `app/src/main/**/*.kt` — untouched
- `app/src/test/java/**/*.kt` — untouched (no new unit tests — the verification artifact is the markdown matrix)

Only `app/src/test/manual/phase-04-mouse-scroll-smoke.md` was added, and it is the only file in commit `922d4c8e`.

## Next Phase Readiness

- **Blocker to Phase 4 closure:** YES — Phase 4 end-to-end verification (Task 2 of Plan 04-04) must complete with Row 1 PASSing before MOUSE-06 can be marked complete. If Row 1 fails, the Pitfall 1 contingency gap-closure plan must complete.
- **Ready for human handoff:** YES — the smoke-test doc is committed (`922d4c8e`) and ready to be opened by the tester. All instructions are self-contained; no additional planning artifacts are needed for the human run.
- **Contingency code is pre-sketched:** YES — if Row 1 fails, the contingency section points to RESEARCH.md §Pitfall 1 Strategy (modifier-composition gating). The pivot is single-file, small — `ConsoleScreen.kt` only, swapping unconditional `.pointerInput(... early-return ...)` for conditional `Modifier.then(if (gates) Modifier.pointerInput(...) else Modifier)`. A new autonomous plan can ship this in one commit.

**No blockers to SUMMARY.md itself.** Task 2 deferral is by design — the plan is `autonomous: false` specifically because the decisive verification requires hardware.

## Self-Check: PASSED

Verification of claims in this summary:

**Files created present on disk:**
- `app/src/test/manual/phase-04-mouse-scroll-smoke.md` (54 lines, 11 matrix rows present) — FOUND ✓

**Commits present in git log:**
- `922d4c8e test(04-04): add Phase 4 manual smoke matrix for MOUSE-02/05/06 on-device verification` — FOUND ✓

**Plan-verification automated checks (from Plan 04-04 `<verification>` block):**
- `test -f app/src/test/manual/phase-04-mouse-scroll-smoke.md` → PASS ✓
- `grep -c "^| [0-9]" ... == 11` → 11 ✓
- `grep -c "MOUSE-02\|MOUSE-05\|MOUSE-06" ... ≥ 4` → 9 ✓
- `grep -c "Pitfall 1" ... ≥ 2` → 6 ✓
- `grep -c "sendMouseWheel dir" ... ≥ 2` → 5 ✓

**No modifications to STATE.md, ROADMAP.md, or REQUIREMENTS.md** — VERIFIED (`git status --short` clean of planning-state files; commit `922d4c8e` touches only `app/src/test/manual/phase-04-mouse-scroll-smoke.md`) ✓

---

*Phase: 04-scroll-gesture-forwarding*
*Plan: 04*
*Completed (Task 1 only): 2026-04-21*
*Phase status: AWAITING HUMAN SMOKE TEST — Task 2 pending human driver*
