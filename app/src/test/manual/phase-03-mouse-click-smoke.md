# Phase 3 Manual Smoke Test — Touch Click Forwarding

**Requirement coverage:** MOUSE-01 (end-to-end regression), MOUSE-07 (app compatibility — tmux / vim / nano / mc).
**Preconditions:** Debug APK built from the Phase 3 branch installed on a PHYSICAL Android device (not an emulator — touch-event timing differs). Linux SSH host reachable with `bash`, `tmux`, `vim`, `nano`, `mc` installed. ConnectBot host profile created and known-working.

**Observability:** The bridge logs `Timber.d("sendMouseClick row=%d col=%d state=%s", row, col, state::class.simpleName)` on every outer-onTap invocation. Run `adb logcat -v time | grep -E "(sendMouseClick|ConnectBot)"` in one terminal window while testing.

## How to run

1. Connect the Android device to the host machine via USB; enable USB debugging.
2. Run `adb logcat -c` to clear logs, then `adb logcat -v time -s org.connectbot:* | grep -E "sendMouseClick|updateMouseReportingState"` in a dedicated terminal.
3. Launch ConnectBot on the device; connect to the test host.
4. Execute rows 1 through 9 in order. After each row, fill in the **Result** column (✅ PASS / ❌ FAIL / ⚠️ PARTIAL) and jot observations.
5. If Row 1 (Pitfall 1 validation) FAILS, STOP and escalate to Task 2 contingency.

## Smoke Test Matrix

| # | Test | Setup | Tap Action | Expected Outcome | Logcat Expected | Result | Observations |
|---|------|-------|-----------|-----------------|----------------|--------|-------------|
| 1 | **Pitfall 1 baseline — tap reaches sendMouseClick with DECSET 1000 active** | SSH in; run `printf '\e[?1000h'` at bash prompt (manually enables X11 mouse tracking); logcat cleared | Single tap anywhere in terminal | `sendMouseClick` Timber log appears in logcat with non-zero row/col AND state=`Enabled`; garbage byte sequence (like `^[[M !!`) appears in bash prompt OR bash rings bell. | `D/... sendMouseClick row=N col=M state=Enabled` | | |
| 2 | **MOUSE-07 tmux pane focus** | SSH in; `tmux new`; `Ctrl-b "` to split pane | Tap the non-focused pane | Cursor focus moves to the tapped pane | `sendMouseClick` log + state=Enabled | | |
| 3 | **MOUSE-07 tmux window switch** | Inside tmux session from row 2; `Ctrl-b c` to create new window | Tap a window name/number on the tmux status bar | tmux switches to the tapped window | `sendMouseClick` log | | |
| 4 | **MOUSE-07 vim cursor** | SSH in; `vim README.md`; type `:set mouse=a` + Enter | Tap any character in the buffer | Cursor jumps to the tapped cell | `sendMouseClick` log | | |
| 5 | **MOUSE-07 nano cursor** | SSH in; `nano -m somefile.txt` (the `-m` flag enables mouse) | Tap mid-line | Cursor positions at tap | `sendMouseClick` log | | |
| 6 | **MOUSE-07 mc panel** | SSH in; `mc` | Tap a file row in either panel | File row highlights / selects | `sendMouseClick` log | | |
| 7 | **Regression — plain-bash tap (Disabled path)** | SSH in; stay at bash prompt (DECSET 1000 NOT sent) | Single tap in terminal | Soft keyboard appears; NO garbage bytes (no `^[[M ...` in the shell) | No `sendMouseClick` with state=Enabled; may see state=Disabled OR no log at all | | |
| 8 | **State flip mid-session — vim → :q → bash** | SSH in; `vim`, verify Row 4 works; `:q!` back to bash | In bash: single tap | Soft keyboard appears; no bytes emitted to the shell | `sendMouseClick` log (if any) shows state=Disabled | | |
| 9 | **Regression — long-press still reaches termlib** | SSH in; at plain bash prompt (no DECSET) | Long-press (~500ms hold) on visible output text | termlib selection magnifier + drag handles appear; selection can be dragged | NO `sendMouseClick` log (long-press is NOT a confirmed tap) | | |

## Pitfall 1 contingency

If Row 1 FAILS (the `sendMouseClick` Timber log does NOT appear when DECSET 1000 is active), the baseline `detectTapGestures.onTap` is being suppressed by termlib's inner gesture handler consuming the down event. Escalate to the contingency task (Plan 03-03 Task 2) which implements RESEARCH.md Pitfall 1 Strategy C: an Initial-pass sibling `pointerInput` on the same Box that consumes the down event when `mouseReportingState is Enabled`, so termlib's Main-pass `awaitFirstDown(requireUnconsumed = true)` skips the gesture and leaves our Main-pass `detectTapGestures` free to fire on the up event.

**Contingency trigger condition:** Row 1 shows ❌ FAIL.
**If Rows 2-6 fail but Row 1 passes:** the problem is app-specific (remote app mouse mode, encoding choice) — NOT a Pitfall 1 suppression issue. File a separate investigation issue instead of running Task 2.

## Known limitations (not blockers)

- Row marked "Pinch-zoom then tap" from RESEARCH.md §Pitfall 5 is intentionally OMITTED — Phase 3 scope is zoom=1.0x only per CONTEXT.md. Document as future work.
- If the remote host's `tmux.conf` has `set -g mouse off`, Row 2 will not send DECSET 1000 — tester must `set -g mouse on` in the tmux session via `:set -g mouse on` (prompt) or `tmux set -g mouse on` from shell.

## Sign-off

- [ ] Rows 1-9 executed on a physical device
- [ ] All rows PASS (or contingency applied and rows re-executed PASS)
- [ ] Logcat filter was active during execution
- [ ] Observations field populated for any ⚠️ PARTIAL row
- [ ] Result recorded with tester name and device / Android version

**Tester:** ___________________  **Date:** __________  **Device/Android:** __________
