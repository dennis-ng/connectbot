# Phase 4 Manual Smoke Test — Scroll Gesture Forwarding

**Requirement coverage:** MOUSE-02 (natural-direction wheel byte forwarding), MOUSE-05 (alt-screen wheel events to remote), MOUSE-06 (main-screen native scrollback preserved — Pitfall 1 regression).
**Preconditions:** Debug APK built from the Phase 4 branch installed on a PHYSICAL Android device (not an emulator — touch-event timing and fling velocity differ). Linux SSH host reachable with `bash`, `tmux`, `vim`, `nano`, `less` installed. ConnectBot host profile created and known-working. Phase 3 smoke matrix already passed (touch clicks work) on the same device.

**Observability:** The bridge logs `Timber.d("sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s", ...)` on every scroll-pointerInput emission (stable format declared in `TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL`). Additionally, `updateAlternateScreenActive(active)` (internal Relay-driven setter) can be traced indirectly via the alt-screen state observed in `sendMouseWheel` logs. Run `adb logcat -v time | grep -E "(sendMouseWheel|updateAlternateScreenActive|ConnectBot)"` in one terminal window while testing.

## How to run

1. Connect the Android device to the host machine via USB; enable USB debugging.
2. Run `adb logcat -c` to clear logs, then `adb logcat -v time -s org.connectbot:* | grep -E "sendMouseWheel|updateAlternateScreenActive"` in a dedicated terminal.
3. Launch ConnectBot on the device; connect to the test host.
4. Execute rows 1 through 11 in order. After each row, fill in the **Result** column (✅ PASS / ❌ FAIL / ⚠️ PARTIAL) and jot observations.
5. If Row 1 (Pitfall 1 baseline — main-screen scrollback) FAILS, STOP and escalate to the Pitfall 1 contingency (see below).

## Smoke Test Matrix

| # | Test | Setup | Gesture Action | Expected Outcome | Logcat Expected | Result | Observations |
|---|------|-------|---------------|-----------------|----------------|--------|-------------|
| 1 | **Pitfall 1 baseline — MOUSE-06 main-screen scrollback** | SSH in; stay at bash prompt (no DECSET); fill screen with `ls -la /usr/bin`; wait 1 second | Swipe DOWN slowly (finger moves from mid-screen toward top) ~3× screen heights of motion total | Termlib's native scrollback panel appears / scrollback pans; NO garbage bytes appear at the shell; logcat shows NO `sendMouseWheel` emissions | NO `sendMouseWheel` log lines with `state=Enabled` | | |
| 2 | **MOUSE-05 vim — alt-screen wheel forwarding** | SSH in; `vim /etc/services` (large file, enters alt-screen via DECSET 1049); type `:set mouse=a` + Enter | Swipe DOWN (finger moves from top toward bottom) for ~2× screen heights | vim scrolls content UP — earlier lines revealed — status bar shows ~30+ line advance; cursor stays within the visible region | ≥ 1 `sendMouseWheel dir=UP ... state=Enabled altScreen=true` | | |
| 3 | **MOUSE-05 vim — reverse direction** | Continue from Row 2 (still in vim) | Swipe UP (finger moves from bottom toward top) | vim scrolls content DOWN — later lines revealed | ≥ 1 `sendMouseWheel dir=DOWN ... state=Enabled altScreen=true` | | |
| 4 | **MOUSE-05 tmux + less scroll** | SSH in; `tmux new`; inside tmux: `set -g mouse on` then `less /var/log/syslog` (OR any long file) | Swipe DOWN slowly in the less pane | less scrolls content UP (earlier lines revealed); less remains in view | ≥ 1 `sendMouseWheel ... state=Enabled altScreen=true` | | |
| 5 | **MOUSE-05 nano scroll** | SSH in; `nano -m /var/log/syslog` (the `-m` flag enables mouse) | Swipe DOWN slowly | nano page-scrolls content UP; cursor position updates | ≥ 1 `sendMouseWheel ... state=Enabled altScreen=true` | | |
| 6 | **MOUSE-02 natural direction — D-12 sign convention** | In vim from Row 2; move cursor to line 1 with `gg` | Swipe DOWN deliberately (content should follow finger — move downward on screen = reveal earlier text) | Content scrolls as expected for "natural scroll" — earlier lines come into view from the top; cursor column stable | `sendMouseWheel dir=UP` logs (swipe DOWN finger → wheel UP per D-12) | | |
| 7 | **Gate correctness — DECSET 1000 without alt-screen** | SSH in; at bash (no alt-screen); run `printf '\e[?1000h\e[?1006h'` | Swipe DOWN | Should NOT forward wheel events; termlib scrollback panel appears instead (both gates must pass — MOUSE-06 compatibility) | `sendMouseWheel` log MAY appear with `altScreen=false state=Enabled` but NO bytes should reach remote (bridge gates out) | | |
| 8 | **State flip mid-session — vim ↔ bash** | SSH in; `vim somefile`, verify Row 2 works; `:q!` back to bash; wait 1 sec | At bash: swipe DOWN | Termlib scrollback works; no wheel bytes to remote | `sendMouseWheel` with `altScreen=false` OR no log (gate denied); then re-entering `vim` → `sendMouseWheel altScreen=true` resumes | | |
| 9 | **Horizontal swipe non-interference (Pitfall 7)** | Continue in vim (alt-screen, mouse reporting active) | Swipe HORIZONTALLY left-to-right across full screen width | NO wheel events emitted (orientation lock); vim may register column cursor-move via click if orientation lock doesn't fully filter — document behavior | NO `sendMouseWheel` log OR zero-count | | |
| 10 | **Fast fling — accumulator stability** | In vim (Row 2 setup) | Rapid fling swipe (fast motion from bottom to top of screen) | Multiple wheel events emitted; content scrolls smoothly — ~10-30 ticks of scroll in a single fling; no app crash, no garbage bytes | Many `sendMouseWheel dir=DOWN` logs in logcat; no exceptions; Timber log not truncated | | |
| 11 | **Cross-bridge switching** | Connect to host A, create a second session to host B from the host list | In host A: swipe (expect wheel events to host A); switch to host B via MainActivity nav; swipe | ONLY host B receives wheel bytes during the second swipe; host A's session log shows no stray bytes after the bridge switch | `Timber.d("sendMouseWheel ...")` log lines show ONE bridge per swipe (no cross-emission) | | |

## Pitfall 1 contingency

If Row 1 FAILS (termlib's native scrollback does NOT engage on main-screen swipe when our sibling scroll `pointerInput` is installed), the sibling `pointerInput` is altering Compose pointer dispatch in a way that suppresses termlib's inner `GestureType.Scroll` handler. Escalate to a gap-closure plan implementing RESEARCH.md §Pitfall 1 Strategy: modifier-composition gating (install the scroll `pointerInput` only when BOTH gates pass, via a conditional `Modifier.then(...)` or a `val scrollMod = if (gates) Modifier.pointerInput(...) else Modifier`). The alternative (leaving the current installation) breaks MOUSE-06.

**Contingency trigger condition:** Row 1 shows ❌ FAIL (scrollback does not engage).
**If Rows 2-10 fail but Row 1 passes:** the problem is elsewhere (remote app mouse config, encoding mismatch, log format mismatch) — NOT a Pitfall 1 suppression issue. File a separate investigation issue.

## Known limitations (not blockers)

- Row 9 (horizontal swipe) may register a small vertical drift that still emits a single spurious wheel event on long horizontal strokes. Orientation lock uses `viewConfiguration.touchSlop` (typically 8dp); lowering this would over-reject legitimate vertical swipes. Acceptable trade-off; document if observed.
- Modifier-key + wheel events (Shift/Ctrl+scroll) are out of scope (v2 — see REQUIREMENTS.md MOUSE-V2-01+). If a remote app emits `CSI ? 1000 h` with expectations of modifier-gated wheel, it will see plain wheel events.
- Downloadable fonts (google flavor) load async; rapid connect → swipe before font load completes could trigger the Pitfall 4 guard (`cellHeightPx <= 0f`). Test on `oss` flavor first to rule out; on `google` flavor, wait 2 seconds after font picker loads before scrolling.
- Multi-finger / pinch-zoom gestures are handled by termlib's internal `GestureType.Zoom`; they are NOT intercepted by our sibling scroll pointerInput (single-finger vertical drag only, per D-05).

## Sign-off

- [ ] Rows 1-11 executed on a physical device
- [ ] All rows PASS (or contingency applied and rows re-executed PASS)
- [ ] Logcat filter was active during execution
- [ ] Observations field populated for any ⚠️ PARTIAL row
- [ ] Result recorded with tester name and device / Android version

**Tester:** ___________________  **Date:** __________  **Device/Android:** __________
