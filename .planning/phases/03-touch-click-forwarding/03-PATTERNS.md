# Phase 3: Touch Click Forwarding - Pattern Map

**Mapped:** 2026-04-18
**Files analyzed:** 7 (2 create + 2 modify + 3 tests)
**Analogs found:** 7 / 7

## File Classification

| New/Modified File | Role | Data Flow | Closest Analog | Match Quality |
|-------------------|------|-----------|----------------|---------------|
| `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` | service / protocol-encoder | transform (pure byte encoding) | `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` | exact (mirror — parser/encoder symmetry, same package) |
| `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` | service / helper (pure math + thin Android facade) | transform (pixels → cell coords) | `app/src/main/java/org/connectbot/service/MouseReportingState.kt` (sealed/data class layout) + `TerminalBridge.setFontSize` (Paint+FontMetrics pattern) | role-match (no direct analog for pixel-geometry helper) |
| `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (modify — add `sendMouseClick`) | service / bridge method | request-response (app → transport write) | `TerminalBridge.injectString` (same file, line 522-530) | exact (identical transport path) |
| `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (modify — wrap Terminal in Box+pointerInput) | UI / composable | event-driven (pointer event → bridge call) | `app/src/main/java/org/connectbot/ui/components/TerminalKeyboard.kt:189-199` (Surface + pointerInput + detectTapGestures + tryAwaitRelease) | exact (in-tree `detectTapGestures` with `onPress` + `tryAwaitRelease`) |
| `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` | test / pure-JVM unit | N/A | `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` | exact (mirror — same helper style, AssertJ + JUnit, Charsets.ISO_8859_1 byte feed) |
| `app/src/test/java/org/connectbot/service/TerminalCellMetricsTest.kt` | test / pure-JVM unit | N/A | `app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt` (simple AssertJ-driven property tests) | role-match (no Robolectric needed if measurer is injected per RESEARCH §Open Question 4) |
| `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseClickTest.kt` | test / state-gate + transport verification | N/A | `app/src/test/java/org/connectbot/ui/screens/console/ConsoleViewModelTest.kt` (Mockito `mock<TerminalBridge>()` + `whenever`) | role-match (TerminalBridge ctor requires TerminalManager — see "Testing TerminalBridge" shared pattern below) |

## Pattern Assignments

### `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` (service, transform)

**Analog:** `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt`

**License header + package** (MouseSequenceParser.kt lines 1-18) — copy verbatim:
```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.connectbot.service
```

**No imports** (pure-JVM pattern, mirrors `MouseSequenceParser` which has zero imports beyond package).

**KDoc style for top-level protocol class** (MouseSequenceParser.kt lines 20-30):
```kotlin
/**
 * Stateful parser for DECSET / DECRESET mouse-reporting escape sequences.
 *
 * Feed byte ranges in via [parse]; the parser maintains cross-call state ...
 *
 * The parser never modifies the input buffer — bytes pass through to the
 * terminal emulator unchanged.
 */
```
→ Mirror structure for `MouseEventEncoder`: one-line intent, a paragraph on how callers use it, a paragraph on invariants.

**Sealed/enum declaration placement** (MouseReportingState.kt lines 23-42) — declare `MouseButton` and `MouseEventType` enums in the same file or a sibling `MouseEventTypes.kt`, matching how `MouseEncodingFormat` + `MouseReportingState` co-habitate:
```kotlin
enum class MouseEncodingFormat {
    /** Legacy X11 encoding (DECSET 1000 / 1002 / 1003 without 1006). */
    X11_NORMAL,
    /** SGR extended encoding (DECSET 1006). */
    SGR_EXTENDED
}
```
→ Copy KDoc-per-value pattern for `MouseButton.LEFT` and `MouseEventType.{PRESS, RELEASE}`.

**Companion object with hex/ASCII constants** (MouseSequenceParser.kt lines 202-209):
```kotlin
private companion object {
    const val ESC: Int = 0x1B
    const val CSI_OPEN: Int = 0x5B // '['
    const val PRIVATE_MARKER: Int = 0x3F // '?'

    fun isParamByte(b: Int): Boolean = b in 0x30..0x3F
    fun isFinalByte(b: Int): Boolean = b in 0x40..0x7E
}
```
→ For `MouseEventEncoder`, use a `private companion object` with `ESC`, `CSI_OPEN`, `SGR_INTRO = 0x3C // '<'`, `X11_INTRO = 'M'.code.toByte()`, `X11_MAX_COORD = 223`, `X11_COORD_OFFSET = 32`, `X11_RELEASE_BUTTON = 3`.

**Use `when` expression for encoding dispatch** (mirrors the `when (phase)` dispatch in `MouseSequenceParser.parse` lines 64-108):
```kotlin
return when (encoding) {
    MouseEncodingFormat.X11_NORMAL -> encodeX11(button, row, col, eventType)
    MouseEncodingFormat.SGR_EXTENDED -> encodeSgr(button, row, col, eventType)
}
```

**Object vs class choice:** `MouseSequenceParser` is a `class` because it carries state (`phase`, `paramBuffer`, `legacyActive`, `sgrActive`, `lastEmitted`). `MouseEventEncoder` is **stateless** — prefer `object MouseEventEncoder { ... }` (matches RESEARCH.md §Example 1 `object MouseEventEncoder`). This is CONTEXT.md Claude's Discretion item resolved.

**Core transform pattern (from RESEARCH.md §Example 1, verified against xterm spec):**
```kotlin
private fun encodeX11(button: MouseButton, row: Int, col: Int, eventType: MouseEventType): ByteArray {
    val cb = when (eventType) {
        MouseEventType.PRESS -> button.code          // LEFT = 0
        MouseEventType.RELEASE -> X11_RELEASE_BUTTON // 3
    }
    val cx = col.coerceIn(1, X11_MAX_COORD)
    val cy = row.coerceIn(1, X11_MAX_COORD)
    return byteArrayOf(
        ESC.toByte(), '['.code.toByte(), 'M'.code.toByte(),
        (cb + X11_COORD_OFFSET).toByte(),
        (cx + X11_COORD_OFFSET).toByte(),
        (cy + X11_COORD_OFFSET).toByte()
    )
}

private fun encodeSgr(button: MouseButton, row: Int, col: Int, eventType: MouseEventType): ByteArray {
    val terminator = when (eventType) {
        MouseEventType.PRESS -> 'M'
        MouseEventType.RELEASE -> 'm'
    }
    val body = "\u001B[<${button.code};$col;$row$terminator"
    return body.toByteArray(Charsets.ISO_8859_1)
}
```

**Error handling:** No exceptions thrown — `coerceIn` absorbs out-of-range coords (CONTEXT.md D-08). Mirrors `MouseSequenceParser.parse` which returns silently on malformed input (line 83, 107).

---

### `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` (service, transform)

**Analog (structural):** `app/src/main/java/org/connectbot/service/MouseReportingState.kt` for data-class layout; `TerminalBridge.setFontSize` (line 689-702) for Paint/FontMetrics API usage.

**License header + package** — copy lines 1-18 of `MouseReportingState.kt` verbatim.

**Imports needed** (mirrors `TerminalBridge.kt` line 23-24 for Paint/Typeface):
```kotlin
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
```

**Data class pattern** (mirrors `MouseReportingState.Enabled` data class, lines 40-42):
```kotlin
/**
 * Rendered cell dimensions in pixels, computed from the terminal's Typeface
 * and font size. Used to translate tap pixel offsets into terminal row/column
 * coordinates. Match termlib's internal formulae ...
 */
data class CellMetrics(val cellWidthPx: Float, val cellHeightPx: Float)
```

**Paint-based measurement pattern** (from `TerminalBridge.kt` line 689-702 — but **correct** the formula per RESEARCH.md Pitfall 3):
```kotlin
// TerminalBridge.kt:689-702 uses measureText("X") + (descent - top) — DO NOT COPY VERBATIM.
// Termlib internally uses measureText("M") + (descent - ascent) (verified by bytecode).
// We MUST match termlib, not TerminalBridge, so cell hit-targeting aligns with rendered glyphs.
val paint = TextPaint().apply {
    this.typeface = typeface
    textSize = with(density) { fontSizeSp.sp.toPx() }
}
val cellWidth = paint.measureText("M")
val fm = paint.fontMetrics
val cellHeight = fm.descent - fm.ascent
```

**Pure-JVM math function** (the testable path — no Android imports in signature):
```kotlin
/** Pure-JVM — unit-testable with plain JUnit + AssertJ, no Robolectric. */
fun pixelToCell(
    offsetX: Float,
    offsetY: Float,
    metrics: CellMetrics,
    rows: Int,
    cols: Int
): Pair<Int, Int> {
    // No border subtraction — Modifier.border doesn't pad (RESEARCH Pitfall 2).
    val col = (offsetX / metrics.cellWidthPx).toInt() + 1   // 1-based per mouse protocol
    val row = (offsetY / metrics.cellHeightPx).toInt() + 1
    return row.coerceIn(1, rows) to col.coerceIn(1, cols)
}
```
→ Take raw `Float`s, not `Offset`, so the test can be pure-JVM. The Compose-facing overload is a one-line wrapper: `fun pixelToCell(offset: Offset, ...) = pixelToCell(offset.x, offset.y, ...)`.

**Per RESEARCH Open Question 4 (recommendation):** Inject the measurer as a lambda so `computeCellMetrics` is also pure-JVM testable:
```kotlin
internal fun computeCellMetrics(
    measureM: () -> Float,
    ascent: () -> Float,
    descent: () -> Float
): CellMetrics = CellMetrics(measureM(), descent() - ascent())

/** Android-facing overload — not unit-testable without Robolectric. */
fun computeCellMetrics(typeface: Typeface, fontSizeSp: Float, density: Density): CellMetrics {
    val paint = TextPaint().apply {
        this.typeface = typeface
        textSize = with(density) { fontSizeSp.sp.toPx() }
    }
    val fm = paint.fontMetrics
    return computeCellMetrics({ paint.measureText("M") }, { fm.ascent }, { fm.descent })
}
```

---

### `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — Add `sendMouseClick(row, col)` (service, request-response)

**Analog (same-file sibling):** `TerminalBridge.injectString` at lines 518-530.

**Exact template to mirror** (lines 518-530):
```kotlin
/**
 * Inject a specific string into this terminal. Used for post-login strings
 * and pasting clipboard.
 */
fun injectString(string: String?) {
    if (string == null || string.isEmpty()) {
        return
    }

    transportOperations.trySend(
        TransportOperation.WriteData(string.toByteArray(charset(encoding)))
    )
}
```

**Apply this exact shape** — early-return guard, then `transportOperations.trySend(TransportOperation.WriteData(bytes))`. Visibility is `public` (match `injectString` per RESEARCH Open Question 2):
```kotlin
/**
 * Send a mouse left-click (press + release) at the given 1-based [row]/[col]
 * to the remote application, using the encoding currently enabled via DECSET.
 * No-op if the remote has not enabled mouse reporting.
 */
fun sendMouseClick(row: Int, col: Int) {
    val state = _mouseReportingState.value
    if (state !is MouseReportingState.Enabled) {
        return
    }
    val press = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, MouseEventType.PRESS, state.encoding
    )
    val release = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, MouseEventType.RELEASE, state.encoding
    )
    // Concatenate so press+release ship as one transport.write() (RESEARCH Pitfall 7).
    transportOperations.trySend(
        TransportOperation.WriteData(press + release)
    )
}
```

**State-flow read pattern** (from `TerminalBridge.kt` line 1058-1060 — precedent set in Phase 2):
```kotlin
internal fun updateMouseReportingState(state: MouseReportingState) {
    _mouseReportingState.value = state
}
```
→ We read `_mouseReportingState.value` directly (same-file access, no public API needed for reads).

**Placement in file:** insert `sendMouseClick` immediately after `injectString` (after line 530, before `requestOpenTextInput` at line 532) so sibling methods stay grouped.

**No new imports needed** — `MouseEventEncoder`, `MouseButton`, `MouseEventType`, `MouseReportingState`, `MouseEncodingFormat` all live in the same `org.connectbot.service` package.

---

### `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — Wrap `Terminal(...)` in `Box + pointerInput` (UI, event-driven)

**Analog:** `app/src/main/java/org/connectbot/ui/components/TerminalKeyboard.kt` lines 189-199.

**Imports to add** (top of ConsoleScreen.kt, alphabetical):
```kotlin
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
// LocalDensity is already available via androidx.compose.ui.platform if not imported
import androidx.compose.ui.platform.LocalDensity
```
(Verify `LocalDensity` not already imported — `TerminalKeyboard.kt` imports `pointerInput` at line 60, `detectTapGestures` at line 23.)

**Exact `detectTapGestures` + `pointerInput` pattern** from `TerminalKeyboard.kt` lines 189-199 (Surface.modifier; we mirror for a `Box.modifier`):
```kotlin
Surface(
    modifier = modifier
        .pointerInput(Unit) {
            // Reset timer on any touch interaction
            detectTapGestures(
                onPress = {
                    onInteraction()
                    tryAwaitRelease()
                }
            )
        }
        ...
```
→ Wrap the existing `Terminal(...)` call (ConsoleScreen.kt lines 497-519) in a `Box(Modifier.pointerInput(bridge) { detectTapGestures(onTap = { offset -> ... }) })`. Use `bridge` as the pointerInput key (not `Unit`) so the handler resets when switching bridges (CONTEXT.md D-01, RESEARCH §Pattern "Integration Points").

**State-flow collection pattern** (already in scope at ConsoleScreen.kt line 484 — mirror for `mouseReportingState`):
```kotlin
// Existing (line 484):
val fontSize by bridge.fontSizeFlow.collectAsState()
```
→ Add above the `Terminal(...)` call:
```kotlin
val mouseReportingState by bridge.mouseReportingState.collectAsState()
val density = LocalDensity.current
```

**Composition template** — the minimal diff at lines 497-519 is:
```kotlin
Box(
    modifier = Modifier
        .fillMaxSize()
        .pointerInput(bridge) {
            detectTapGestures(onTap = { offset ->
                if (mouseReportingState is MouseReportingState.Enabled) {
                    val metrics = computeCellMetrics(
                        fontResult.typeface, fontSize, density
                    )
                    val dims = bridge.terminalEmulator.dimensions
                    val (row, col) = pixelToCell(offset, metrics, dims.rows, dims.columns)
                    bridge.sendMouseClick(row, col)
                }
                // Always reset UX timers on any tap (D-02 — title bar + kbd timer).
                handleTerminalInteraction()
            })
        }
) {
    Terminal(
        terminalEmulator = bridge.terminalEmulator,
        modifier = Modifier
            .fillMaxSize()
            .padding(...),
        // ... existing params unchanged ...
        onTerminalTap = {
            // When mouse reporting is Disabled, our outer onTap already ran
            // handleTerminalInteraction(); avoid double-firing by no-op here.
            // (Planner may decide to keep existing behavior — see Claude's
            // Discretion D-02 note about calling handleTerminalInteraction()
            // in both gated paths.)
        },
        // ...
    )
}
```

**CRITICAL INTERACTION NOTE** — RESEARCH Pitfall 1 documents that termlib's inner `awaitEachGesture` may consume the down event. Our `detectTapGestures.onTap` may never fire under `DECSET 1000` unless termlib's tap path leaves the up event unconsumed. Planner must schedule a Wave-1 manual smoke test before declaring wiring complete. Fallback strategy documented in RESEARCH Pitfall 1 (C).

---

### `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` (test, pure-JVM unit)

**Analog:** `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt`

**Full imports block** (MouseSequenceParserTest.kt lines 17-22) — copy verbatim:
```kotlin
package org.connectbot.service

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
```

**Test class skeleton** (lines 23-32):
```kotlin
class MouseSequenceParserTest {

    private val events = mutableListOf<MouseReportingState>()
    private val parser = MouseSequenceParser { events.add(it) }

    private fun feed(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        parser.parse(bytes, 0, bytes.size)
    }
```
→ For `MouseEventEncoderTest`, since encoder is stateless `object`, no fields needed. Declare helper if useful:
```kotlin
class MouseEventEncoderTest {

    private fun encode(
        row: Int, col: Int,
        eventType: MouseEventType,
        encoding: MouseEncodingFormat
    ): ByteArray = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, eventType, encoding
    )
    // ...
}
```

**Test naming convention** — backtick-quoted human-readable names (lines 34, 42, 50, 86, 107, 118):
```kotlin
@Test
fun `DECSET 1000 transitions to Enabled X11_NORMAL`() { ... }

@Test
fun `DECSET 1000 then 1006 upgrades X11 to SGR`() { ... }

@Test
fun `sequence split across two parse calls still resolves`() { ... }
```
→ Mirror for encoder:
- `` `X11_NORMAL press at col 5 row 3 emits CSI M SP percent hash`` ``
- `` `X11_NORMAL release at col 5 row 3 emits CSI M hash percent hash`` ``
- `` `SGR_EXTENDED press at col 5 row 3 emits CSI lt 0 semi 5 semi 3 M`` ``
- `` `SGR_EXTENDED release at col 5 row 3 emits CSI lt 0 semi 5 semi 3 m`` ``
- `` `X11_NORMAL clamps col above 223 to 223`` ``
- `` `X11_NORMAL clamps row above 223 to 223`` ``
- `` `X11_NORMAL clamps col 0 to 1`` ``
- `` `SGR_EXTENDED does not clamp col above 223`` ``

**AssertJ byte-array assertion pattern** (MouseSequenceParserTest.kt lines 36-39):
```kotlin
assertThat(events).containsExactly(
    MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
)
```
→ For byte arrays use AssertJ's `containsExactly` on bytes or `isEqualTo`:
```kotlin
assertThat(encode(3, 5, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
    .containsExactly(0x1B, 0x5B, 0x4D, 0x20, 0x25, 0x23)
// or:
assertThat(bytes).isEqualTo(
    byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x25, 0x23)
)
```

**Verified byte vectors for assertions** (copy from RESEARCH.md §Example 2, Example tables for (5,3) / (1,1) / (224, 50) / (100, 100)). Those tables are the authoritative test spec.

**File header license** — copy lines 1-18 of `MouseSequenceParserTest.kt` verbatim.

---

### `app/src/test/java/org/connectbot/service/TerminalCellMetricsTest.kt` (test, pure-JVM unit)

**Analog:** `app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt` (structural) + `MouseSequenceParserTest.kt` (AssertJ style).

**File header + imports** — same pattern as MouseSequenceParserTest (lines 1-22).

**Simple property-test pattern** (MouseReportingStateTest.kt lines 25-56) — mirror this for `pixelToCell` pure-math tests:
```kotlin
@Test
fun `Enabled data class equality compares encoding`() {
    val a = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    val b = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    val c = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    assertThat(a).isEqualTo(b)
    assertThat(a).isNotEqualTo(c)
}
```
→ Mirror for pixelToCell with Arrange / Act / Assert shape:
```kotlin
@Test
fun `pixelToCell maps origin to row 1 col 1`() {
    val metrics = CellMetrics(cellWidthPx = 10f, cellHeightPx = 20f)
    val (row, col) = pixelToCell(0f, 0f, metrics, rows = 24, cols = 80)
    assertThat(row).isEqualTo(1)
    assertThat(col).isEqualTo(1)
}

@Test
fun `pixelToCell rounds down to the containing cell`() {
    val metrics = CellMetrics(10f, 20f)
    val (row, col) = pixelToCell(49f, 39f, metrics, 24, 80)
    assertThat(row).isEqualTo(2) // 39 / 20 = 1, +1
    assertThat(col).isEqualTo(5) // 49 / 10 = 4, +1
}

@Test
fun `pixelToCell clamps col beyond grid to cols`() {
    val metrics = CellMetrics(10f, 20f)
    val (_, col) = pixelToCell(10_000f, 0f, metrics, 24, 80)
    assertThat(col).isEqualTo(80)
}

@Test
fun `pixelToCell clamps row beyond grid to rows`() { ... }
```

**Injected-measurer test for `computeCellMetrics`** (per RESEARCH Open Question 4 recommendation — keeps the test pure-JVM):
```kotlin
@Test
fun `computeCellMetrics uses measureM for width and descent minus ascent for height`() {
    val metrics = computeCellMetrics(
        measureM = { 12.5f },
        ascent = { -15f },
        descent = { 5f }
    )
    assertThat(metrics.cellWidthPx).isEqualTo(12.5f)
    assertThat(metrics.cellHeightPx).isEqualTo(20f) // 5 - (-15) = 20
}
```

**Robolectric fallback (only if injection approach rejected):** None needed under the injected-measurer design. If planner chooses not to inject, add `@RunWith(RobolectricTestRunner::class)` and test the Android-facing overload — but this is discouraged per CONTEXT.md.

---

### `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseClickTest.kt` (test, state-gate + transport verification)

**Analog:** `app/src/test/java/org/connectbot/ui/screens/console/ConsoleViewModelTest.kt` (Mockito pattern for `TerminalBridge`).

**Challenge:** `TerminalBridge`'s constructor (line 200) requires a live `TerminalManager` + DB-backed profile load at `line 206` — cannot be constructed in a unit test. `transportOperations` is `private`. Three mutually-exclusive strategies; recommend (B):

**Strategy A — Reflection on `transportOperations`:** fragile, requires private-access hack.

**Strategy B (recommended) — Expose internal accessor + fake AbsTransport:**
Add to `TerminalBridge.kt` (internal visibility, same precedent as `updateMouseReportingState` at line 1058):
```kotlin
/**
 * Test-only hook — inject a fake transport and internally kick the processor
 * loop so writes can be observed. Mirrors the `internal` pattern used for
 * `updateMouseReportingState` (line 1058).
 */
@androidx.annotation.VisibleForTesting
internal fun setTransportForTest(t: AbsTransport) {
    transport = t
}
```
→ Then in the test, create a fake `AbsTransport` that captures writes. But this still requires constructing `TerminalBridge` which needs a `TerminalManager`.

**Strategy C (recommended for Wave 0) — Skip TerminalBridge construction; test the encoder+gate logic in isolation by moving the pure decision into a top-level function OR testing via reflection as a last resort.** Pragmatic path: the `sendMouseClick` method body is 10 lines with one branch — a pure-JVM helper extracted from it is the cleanest:

```kotlin
// Inside TerminalBridge (same file, internal fun for test visibility):
@VisibleForTesting
internal fun buildMouseClickBytes(row: Int, col: Int): ByteArray? {
    val state = _mouseReportingState.value
    if (state !is MouseReportingState.Enabled) return null
    val press = MouseEventEncoder.encodeClick(MouseButton.LEFT, row, col, MouseEventType.PRESS, state.encoding)
    val release = MouseEventEncoder.encodeClick(MouseButton.LEFT, row, col, MouseEventType.RELEASE, state.encoding)
    return press + release
}

fun sendMouseClick(row: Int, col: Int) {
    val bytes = buildMouseClickBytes(row, col) ?: return
    transportOperations.trySend(TransportOperation.WriteData(bytes))
}
```
→ This is **exactly** the `internal`-for-test precedent set in Phase 2 (TerminalBridge.kt:1058 `internal fun updateMouseReportingState` — compare lines 1050-1060). Combined with the existing `internal updateMouseReportingState` the test can drive state + observe bytes without touching the private channel OR building a full `TerminalBridge`.

Wait — `buildMouseClickBytes` still lives on the bridge instance which is hard to construct. **The cleanest resolution is to make it a top-level function in `MouseEventEncoder.kt`**:
```kotlin
// In MouseEventEncoder.kt, add:
fun encodeClickPair(
    row: Int, col: Int,
    state: MouseReportingState
): ByteArray? {
    if (state !is MouseReportingState.Enabled) return null
    val press = MouseEventEncoder.encodeClick(MouseButton.LEFT, row, col, MouseEventType.PRESS, state.encoding)
    val release = MouseEventEncoder.encodeClick(MouseButton.LEFT, row, col, MouseEventType.RELEASE, state.encoding)
    return press + release
}
```
→ Then `TerminalBridge.sendMouseClick` is a 3-line wrapper, and the gate + concat logic is unit-tested as pure-JVM in `MouseEventEncoderTest`. The file `TerminalBridgeSendMouseClickTest.kt` can be **dropped entirely** in favor of testing `encodeClickPair(row, col, state)` in `MouseEventEncoderTest`.

**Planner decision needed:** Confirm Strategy C — consolidate test surface into `MouseEventEncoderTest` (gate + encoding + concat) and drop the separate `TerminalBridgeSendMouseClickTest.kt`. This matches the pattern where `MouseReportingStateTest` (state primitive) and `MouseSequenceParserTest` (parsing) are separate but `TerminalBridgeTest` does not exist for the `updateMouseReportingState` plumbing in Phase 2 (which is trivial passthrough). `sendMouseClick` becomes a similar trivial passthrough once the gate+concat is in `encodeClickPair`.

**If planner insists on a bridge-level test** (Strategy B fallback): use Mockito `mock<TerminalBridge>()` like `ConsoleViewModelTest.kt` line 65-69:
```kotlin
terminalManager = mock()
whenever(terminalManager.bridgesFlow).thenReturn(bridgesFlow)
```
→ But cannot mock `sendMouseClick`'s BEHAVIOR with a mock (method body is what we're testing). So mocking is the wrong tool here; Strategy C is the right answer.

---

## Shared Patterns

### License Header (all new `.kt` files)

**Source:** `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` lines 1-16
**Apply to:** Every new file in this phase (5 total)
```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * ... (14 lines) ...
 */
```

### Package Placement

**Source:** Phase 2 files in `org.connectbot.service`
**Apply to:** `MouseEventEncoder.kt`, `TerminalCellMetrics.kt`, all test files
```kotlin
package org.connectbot.service
```
Note: `TerminalCellMetrics` is a UI/service boundary helper, but RESEARCH §"Recommended Project Structure" places it under `service/` per CONTEXT.md canonical_refs — matches Phase 2's `MouseSequenceParser` co-location with `MouseReportingState`.

### Transport Write Path (app → remote)

**Source:** `TerminalBridge.kt` lines 74-79 (sealed class + channel) and lines 522-530 (`injectString`)
**Apply to:** `TerminalBridge.sendMouseClick` (only new caller in Phase 3)
```kotlin
// Declaration (line 74-79):
private sealed class TransportOperation {
    data class WriteData(val data: ByteArray) : TransportOperation()
    ...
}
private val transportOperations = Channel<TransportOperation>(Channel.UNLIMITED)

// Use (line 527-529):
transportOperations.trySend(
    TransportOperation.WriteData(bytes)
)
```
→ **Do NOT** add new `TransportOperation` subclasses or new channels. Reuse `WriteData` exactly.

### StateFlow Read Pattern (compose side)

**Source:** `ConsoleScreen.kt` line 484 + `TerminalBridge.kt` line 1058-1060
**Apply to:** `ConsoleScreen` (collectAsState) + `TerminalBridge.sendMouseClick` (direct `.value` read)
```kotlin
// Compose — recomposition on state change:
val mouseReportingState by bridge.mouseReportingState.collectAsState()

// Bridge method body — one-shot snapshot read:
val state = _mouseReportingState.value
```

### Internal Visibility for Test/Package Access

**Source:** `TerminalBridge.kt` line 1055-1060 (`internal fun updateMouseReportingState`)
**Apply to:** Any new test-only accessor on TerminalBridge (if Strategy B chosen — see TerminalBridgeSendMouseClickTest discussion above). Precedent:
```kotlin
/**
 * `internal` visibility keeps this confined to the service package — UI
 * code should only read `mouseReportingState`, never write to it.
 */
internal fun updateMouseReportingState(state: MouseReportingState) {
    _mouseReportingState.value = state
}
```

### Test File Skeleton

**Source:** `MouseSequenceParserTest.kt` lines 1-32 + `MouseReportingStateTest.kt` lines 1-32
**Apply to:** `MouseEventEncoderTest`, `TerminalCellMetricsTest`

Fixed elements across all service tests:
- License header (lines 1-16)
- `package org.connectbot.service`
- `import org.assertj.core.api.Assertions.assertThat`
- `import org.junit.Test`
- Backtick-quoted `fun \`test behavior description\`()` names
- AssertJ fluent assertions (`assertThat(x).isEqualTo(...)` / `.containsExactly(...)` / `.isNotEqualTo(...)`)
- Zero Robolectric — plain JUnit runner

### Compose pointerInput + detectTapGestures + onPress/tryAwaitRelease

**Source:** `app/src/main/java/org/connectbot/ui/components/TerminalKeyboard.kt` lines 189-199 AND lines 521-528
**Apply to:** `ConsoleScreen.kt` wrapper Box (one use site)
```kotlin
.pointerInput(Unit) {  // or pointerInput(bridge) — see D-01 note
    detectTapGestures(
        onPress = {
            onInteraction()
            tryAwaitRelease()
        }
    )
}
```
→ For `ConsoleScreen`, use `onTap = { offset -> ... }` instead of `onPress` (we need the offset, and `onTap` only fires on confirmed single-tap — mirrors RESEARCH §Diagram). Use `bridge` (not `Unit`) as the `pointerInput` key so the handler resets when bridges change.

## No Analog Found

| File | Role | Data Flow | Reason |
|------|------|-----------|--------|
| (none) | — | — | All seven files have close in-tree analogs. `TerminalCellMetrics`'s "Paint-based geometry helper" role is partial-match (no existing cell-geometry helper — closest is `TerminalBridge.setFontSize` line 689-702), but the pattern pieces — data class shape, Paint API, pure-math function — all have direct analogs. |

## Metadata

**Analog search scope:**
- `app/src/main/java/org/connectbot/service/` (9 files)
- `app/src/main/java/org/connectbot/ui/components/` (1 file: `TerminalKeyboard.kt`)
- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt`
- `app/src/test/java/org/connectbot/service/` (3 files)
- `app/src/test/java/org/connectbot/ui/screens/console/ConsoleViewModelTest.kt`

**Files scanned:** ~15 (targeted ranges, no full-file scans of large files)

**Pattern extraction date:** 2026-04-18
