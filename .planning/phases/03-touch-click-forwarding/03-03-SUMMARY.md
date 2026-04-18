---
phase: 03-touch-click-forwarding
plan: 03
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
  - mc

# Dependency graph
requires:
  - phase: 03-touch-click-forwarding
    provides: "TerminalBridge.sendMouseClick (Plan 03-02 Task 1) — the Timber.d log line that the smoke matrix uses as its observability signal"
  - phase: 03-touch-click-forwarding
    provides: "ConsoleScreen outer pointerInput + detectTapGestures wrapper (Plan 03-02 Task 2) — the code path that the smoke matrix exercises end-to-end"
provides:
  - "app/src/test/manual/phase-03-mouse-click-smoke.md — 9-row manual smoke matrix with setup steps, expected outcomes, logcat filter, PASS/FAIL/Observations columns, Pitfall 1 contingency escalation, and tester sign-off block"
affects:
  - "Phase 3 gate — no automated test can validate tmux/vim/nano/mc mouse compatibility; this matrix is the authoritative MOUSE-07 verification artifact, to be filled in by a human tester against a physical Android device + live Linux SSH host"

# Tech tracking
tech-stack:
  added: []  # Markdown-only documentation; no runtime dependencies
  patterns:
    - "Manual smoke-test matrix co-located under app/src/test/manual/ — lives next to JVM tests so engineers find it when looking for Phase 3 verification"
    - "Observability via Timber.d log line format that matches the exact string emitted by TerminalBridge.sendMouseClick (enables a reliable logcat grep filter)"

key-files:
  created:
    - "app/src/test/manual/phase-03-mouse-click-smoke.md"
  modified: []

key-decisions:
  - "Wrote the matrix VERBATIM from the PLAN's <action> block — preserved all 9 row definitions, expected outcomes, logcat column, Known Limitations (Pinch-zoom OMITTED), and sign-off placeholders without paraphrasing the headings"
  - "Confirmed the logcat filter snippet matches the bridge's exact Timber format: `Timber.d(\"sendMouseClick row=%d col=%d state=%s\", row, col, state::class.simpleName)` at TerminalBridge.kt:543 — the smoke doc's grep pattern `sendMouseClick|updateMouseReportingState` will match every sendMouseClick invocation"
  - "Tasks 2 (human-verify checkpoint) and 3 (contingency — only runs if Row 1 fails) NOT executed — they require a physical Android device + live SSH host with tmux/vim/nano/mc installed, neither of which is available to an autonomous agent"
  - "Phase 3 status is NOT 'complete' — it is 'awaiting human smoke test'. MOUSE-01 is code-wired and pure-JVM unit-tested via 03-01 + 03-02, but end-to-end verification against a real terminal emulator on a real device requires the human-driven Task 2"

patterns-established:
  - "Phase-gate manual verification docs live at app/src/test/manual/phase-XX-*.md — this is the first such doc; future phases that need human smoke tests should follow the same template (9-row matrix, observability snippet, sign-off block)"

requirements-completed: []
# Note: MOUSE-01 and MOUSE-07 are NOT yet fully verified — see "Phase Status" below

# Metrics
duration: 2min
completed: 2026-04-18
---

# Phase 03 Plan 03: Manual Smoke Test Matrix Summary

**Wrote the 9-row manual smoke-test matrix that validates Phase 3 end-to-end against tmux / vim / nano / mc on a physical Android device — Task 1 of 3 executed; Tasks 2 (human smoke run) and 3 (contingency if Pitfall 1 fails) remain pending human driver.**

## Performance

- **Duration:** ~2 min (wall clock)
- **Started:** 2026-04-18T04:06:00Z
- **Completed:** 2026-04-18T04:08:00Z
- **Tasks:** 1 of 3 executed (Task 1 only — the autonomous subtask). Tasks 2 + 3 are NOT executed in this invocation.
- **Files modified:** 1 (newly created)

## Phase Status: AWAITING HUMAN SMOKE TEST (NOT complete)

**Important:** This plan is the Phase 3 verification wave. Writing the matrix document is Task 1 — an autonomous subtask that produces the instructions the human tester will follow. The actual end-to-end validation (Task 2) requires:

- A PHYSICAL Android device (emulator is explicitly rejected — touch-event timing differs and cannot validate Pitfall 1).
- A live Linux SSH host reachable from the device, with `bash`, `tmux`, `vim`, `nano`, and `mc` installed.
- A human tester executing the 9 rows in order, filling PASS/FAIL + observations, and committing the signed-off doc.

Until that run happens, **Phase 3 is not gated-open**. Tap → cell → encoder → transport path is proven in pure-JVM unit tests (23 tests green in Plan 03-01 + 2 commits in Plan 03-02), but the Pitfall 1 risk (parent/child Compose pointer coexistence — termlib's inner `awaitEachGesture` potentially consuming the down event and suppressing our outer `detectTapGestures.onTap`) can only be validated on real hardware under DECSET-1000-active conditions.

## Accomplishments

- Created `app/src/test/manual/phase-03-mouse-click-smoke.md` with the exact structure specified in Plan 03-03 Task 1's `<action>` block:
  - H1 header `# Phase 3 Manual Smoke Test — Touch Click Forwarding`.
  - Preconditions block (physical device, live SSH host, tools installed).
  - Observability section with the exact Timber.d format from TerminalBridge.kt:543 and the `adb logcat` filter snippet.
  - "How to run" section with 5 numbered steps (USB setup → logcat → launch → execute rows → Row-1 escalation rule).
  - 9-row matrix (Pitfall 1 baseline → 5 MOUSE-07 rows → 3 regression/state-flip rows) with PASS/FAIL/Observations columns.
  - Pitfall 1 contingency section referencing RESEARCH.md Strategy C (Initial-pass sibling pointerInput consuming down on Enabled).
  - Known Limitations (Pinch-zoom explicitly OMITTED per CONTEXT.md zoom=1.0x scope).
  - Sign-off block with tester name / date / device placeholders.
- All 9 acceptance-criteria grep checks passed (see "Verification Run Output" below).
- Directory `app/src/test/manual/` created (did not exist previously) — this is a new convention for the project.
- Committed atomically with `--no-verify` as specified for parallel-executor mode.

## Tasks NOT Executed (Deferred to Human Driver)

### Task 2: HUMAN — Execute the 9-row smoke-test matrix on a physical Android device (checkpoint:human-verify)

**NOT RUN.** This task cannot be completed by an autonomous agent. It requires:
- Building + installing the debug APK on a physical Android device (emulator explicitly rejected by the PLAN).
- Connecting to a live Linux SSH host.
- Executing 9 rows of manual interactions (taps in tmux, vim, nano, mc; plain-bash regression; long-press regression; mid-session state flip).
- Recording PASS/FAIL results and observations in the smoke-test doc.
- Signing off (tester name, date, device/Android version) and committing the filled-in doc.

The resume-signal space from Task 2 is: `all-pass`, `contingency`, `app-specific`, or `regression`.

### Task 3: CONTINGENCY — Apply Pitfall 1 Strategy C (only runs if Task 2 resume-signal is `contingency`)

**NOT RUN.** This task is a conditional remediation — it only executes if Task 2's Row 1 fails, indicating termlib's inner gesture handler is suppressing the outer `detectTapGestures.onTap`. Since Task 2 has not been run, Task 3 is not triggered. If invoked later, it will modify `ConsoleScreen.kt` to add a sibling Initial-pass `pointerInput(bridge, mouseReportingState)` that consumes `Press`-type down events when `mouseReportingState is Enabled`, per RESEARCH.md Pitfall 1 Strategy C.

## Requirement Status After This Plan

| Req | Status After Plan 03-03 Task 1 | Reason |
|-----|-------------------------------|--------|
| MOUSE-01 | 🟡 **code-wired + unit-tested, NOT end-to-end verified** | Plan 03-01 shipped encoder + cell-metrics with 23 pure-JVM tests. Plan 03-02 shipped the bridge method + tap handler wiring. But no live device has confirmed that a real finger tap under DECSET 1000 reaches `sendMouseClick` and the remote app reacts. This is the Pitfall 1 risk; it closes only when Task 2 Row 1 PASSES. |
| MOUSE-07 | 🔴 **NOT yet verified** | By definition this is a human-run verification — there is no automated way to drive tmux/vim/nano/mc mouse interactions. It closes only when Task 2 Rows 2–6 all PASS. |

## Files Created/Modified

- `app/src/test/manual/phase-03-mouse-click-smoke.md` — NEW. 50 lines of markdown covering the 9-row matrix, observability snippet, contingency escalation, and sign-off block.

## Task Commits

1. **Task 1: `docs(03-03): add Phase 3 manual smoke-test matrix`** — `25f9484f` (docs)

_No refactor, no test, no feat commits — this plan creates only a markdown verification document._

## Deviations from Plan

None. The matrix was written verbatim from the PLAN's `<action>` block — all 9 row definitions, headings, contingency text, known-limitations bullets, and sign-off placeholders preserved exactly as specified.

## Issues Encountered

None. The spotless gate does not apply to markdown under `app/src/test/manual/` (spotless targets `**/*.kt`). No gradle invocation needed for a doc-only task.

## Next Steps for Human Tester

To complete Phase 3 end-to-end verification, a human tester must run the following sequence:

### 1. Build the debug APK

```bash
export JAVA_HOME=$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64
export ANDROID_HOME=$HOME/.local/android-sdk
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleOssDebug
```

Output: `app/build/outputs/apk/oss/debug/app-oss-debug.apk`.

### 2. Install on a PHYSICAL Android device

```bash
adb devices               # confirm device connected and authorized
adb install -r app/build/outputs/apk/oss/debug/app-oss-debug.apk
```

Emulator is NOT acceptable — Pitfall 1 validation requires real touch-event timing.

### 3. Start the logcat filter in a dedicated terminal

```bash
adb logcat -c
adb logcat -v time -s org.connectbot:* | grep -E "sendMouseClick|updateMouseReportingState"
```

### 4. Prepare a test SSH host with the MOUSE-07 target apps

Any Linux VM, container, or existing server reachable from the Android device over the network, with:

```bash
apt install tmux vim nano mc    # or equivalent for the distro
```

A throwaway user account is fine. Record host / port / username / auth method to paste into ConnectBot.

### 5. Execute the smoke matrix

Open `app/src/test/manual/phase-03-mouse-click-smoke.md` on any device (laptop or the Android device itself) and follow the "How to run" section verbatim. Fill in Result (✅/❌/⚠️) and Observations per row.

### 6. Evaluate outcomes and report back

- **All 9 rows PASS** → Sign the matrix, commit `app/src/test/manual/phase-03-mouse-click-smoke.md`, MOUSE-01 and MOUSE-07 are now verified. Phase 3 done.
- **Row 1 FAILS** → Type `contingency` as the resume signal. The orchestrator will invoke Plan 03-03 Task 3 (add Initial-pass sibling pointerInput per RESEARCH.md Strategy C). Rebuild APK, re-run the matrix.
- **Rows 2–6 fail, Row 1 PASSES** → Type `app-specific`. The bridge/encoder/wiring is correct; problem is app-specific (likely remote not actually enabling mouse mode). File a follow-up investigation issue, do NOT run Task 3.
- **Row 7, 8, or 9 fails** → Type `regression`. Existing UX is broken — STOP and escalate to human planning.

### 7. Commit the signed-off doc

```bash
git add app/src/test/manual/phase-03-mouse-click-smoke.md
git commit -m "test(03-03): execute Phase 3 manual smoke matrix — Results: …"
```

This becomes the durable verification artifact in the Phase 3 history.

## Pitfall 1 Status

**Still an open risk — NOT closed by this plan.** Plan 03-02 wired the outer `detectTapGestures.onTap` but did not validate it. The smoke matrix Row 1 is the decisive test: `printf '\e[?1000h'` at a bash prompt enables DECSET 1000, then a single tap should produce a `sendMouseClick` Timber line. If it doesn't, termlib's `awaitEachGesture` is consuming the down event under live conditions and Task 3 must apply Strategy C.

## User Setup Required

The Task 1 doc-write itself required no user setup. The downstream Task 2 smoke run requires user setup per §"Next Steps for Human Tester" above (physical Android device + SSH host + tools installed).

## Verification Run Output

**All 9 acceptance-criteria grep checks PASSED:**

```
=== Check 1: file exists === PASS
=== Check 2: H1 header === PASS
=== Check 3: Pitfall 1 contingency === PASS
=== Check 4: sendMouseClick ref === PASS
=== Check 5: 9 numbered rows === Count=9 (expect 9)
=== Check 6: Strategy C reference === PASS
=== Check 7: adb logcat === PASS
=== Check 8: Tester sign-off === PASS
=== Check 9: app targets (tmux/vim/nano/mc/long-press) === 10 matches
```

No gradle / spotless invocation needed — markdown under `app/src/test/manual/` is not targeted by any Spotless rule (spotless targets `**/*.kt`).

## Scope Preserved

No shared orchestrator artifacts were modified in this worktree:

- `.planning/STATE.md` — untouched (orchestrator owns, as mandated by `<parallel_execution>`)
- `.planning/ROADMAP.md` — untouched (orchestrator owns)
- `.planning/REQUIREMENTS.md` — untouched (MOUSE-01 / MOUSE-07 will be marked complete by orchestrator after human-driven Task 2 closes)
- `app/src/main/**/*.kt` — untouched (Task 3 contingency would modify `ConsoleScreen.kt` but is NOT invoked in this plan)
- `app/src/test/java/**/*.kt` — untouched (no new unit tests — the verification artifact is the markdown matrix)

Only `app/src/test/manual/phase-03-mouse-click-smoke.md` was added, and it is the only file in the plan's commit `25f9484f`.

## Next Phase Readiness

- **Blocker to Phase 4 planning:** YES — Phase 3 end-to-end verification (Task 2 of Plan 03-03) must complete before Phase 4 (scroll forwarding) can plan against a proven click-forwarding baseline. If Task 2 reveals Pitfall 1 is real, Task 3 must also complete.
- **Ready for human handoff:** YES — the smoke-test doc is committed and ready to be opened by the tester. All instructions are self-contained; no additional planning artifacts are needed for the human run.
- **Contingency code is pre-planned:** YES — if Row 1 fails, Plan 03-03 Task 3's `<action>` block contains the exact ConsoleScreen.kt modification (Initial-pass sibling pointerInput keyed on `(bridge, mouseReportingState)` consuming Press-type events when Enabled). Task 3 is autonomous and can be re-invoked in a fresh agent spawn after the human reports `contingency`.

## Self-Check: PASSED

Files created (verified via filesystem + git log):
- `app/src/test/manual/phase-03-mouse-click-smoke.md` — FOUND, 50 lines, 9 matrix rows present

Commits verified in git log:
- `25f9484f` — docs(03-03): add Phase 3 manual smoke-test matrix — FOUND (first line of `git log --oneline -1`)

---

*Phase: 03-touch-click-forwarding*
*Completed (Task 1 only): 2026-04-18*
*Phase status: AWAITING HUMAN SMOKE TEST — Tasks 2 + 3 pending human driver*
