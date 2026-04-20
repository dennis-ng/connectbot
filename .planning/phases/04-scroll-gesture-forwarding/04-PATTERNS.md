# Phase 4: Scroll Gesture Forwarding - Pattern Map

**Mapped:** 2026-04-21
**Files analyzed:** 10 (5 NEW, 5 MODIFIED)
**Analogs found:** 10 / 10 (100% — Phase 4 is structurally isomorphic to Phases 2 + 3)

## File Classification

| New/Modified File | Role | Data Flow | Closest Analog | Match Quality |
|-------------------|------|-----------|----------------|---------------|
| `app/src/main/java/org/connectbot/service/AltScreenParser.kt` (NEW) | parser (stateful CSI state machine) | byte-stream transform (pass-through + state derivation) | `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` | exact (structural clone, only tracked modes differ) |
| `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` (NEW) | unit test (JUnit + AssertJ) | request-response (byte input → state emission assertions) | `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` | exact |
| `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` (MODIFIED — add WHEEL_UP/WHEEL_DOWN + encodeWheelEvent) | encoder (stateless object) | transform (args → ByteArray) | itself (self-extending); also `encodeClickPair` is the contract mirror for `encodeWheelEvent` | exact (self-analog) |
| `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` (MODIFIED — add wheel tests) | unit test | byte-exact fixture assertions | itself | exact (in-place extension) |
| `app/src/main/java/org/connectbot/service/WheelDirection.kt` (NEW — planner's choice; may fold into encoder) | service-layer enum | n/a | `MouseButton` enum (`MouseEventEncoder.kt:24-27`) or `MouseEncodingFormat` enum (`MouseReportingState.kt:23-29`) | exact |
| `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (MODIFIED — add `_alternateScreenActive` StateFlow + `sendMouseWheel` + `updateAlternateScreenActive`) | bridge-method + StateFlow exposure | request-response (method) + reactive (StateFlow) | existing `_mouseReportingState` field (`TerminalBridge.kt:169-178`) + `updateMouseReportingState` setter (`TerminalBridge.kt:1082-1084`) + `sendMouseClick` method (`TerminalBridge.kt:541-548`) | exact (all three patterns already live in this file) |
| `app/src/main/java/org/connectbot/service/Relay.kt` (MODIFIED — add `altScreenParser` field + parse call) | pipeline wiring (additive parser injection) | byte-stream (pass-through) | existing `mouseSequenceParser` field (`Relay.kt:56-58`) + `parse(...)` call (`Relay.kt:135`) | exact |
| `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (MODIFIED — add sibling scroll `pointerInput` + `alternateScreenActive` observer) | gesture-handler (Compose `pointerInput`) | event-driven (pointer events → bridge method calls) | Phase 3 tap `pointerInput` at `ConsoleScreen.kt:508-564` (same outer Box; sibling modifier) | exact (sibling pattern on same Box) |
| `app/src/test/manual/phase-04-mouse-scroll-smoke.md` (NEW) | manual-smoke doc | human-driven verification matrix | `app/src/test/manual/phase-03-mouse-click-smoke.md` | exact |
| `app/src/androidTest/java/org/connectbot/ui/screens/console/ConsoleScreenScrollTest.kt` (REMOVED per Blocker 3 resolution — manual smoke matrix covers this; kept in manifest for historical traceability only) | ~~instrumentation test (Compose UI Test + Hilt)~~ — superseded by Plan 04-04 manual smoke matrix | n/a | n/a — analog retired | removed |

## Pattern Assignments

### `app/src/main/java/org/connectbot/service/AltScreenParser.kt` (parser, byte-stream transform)

**Analog:** `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` (entire file — 211 lines — is the template)

**License header + package + KDoc class comment** (MouseSequenceParser.kt:1-33) — Phase 4 file must begin with this identical structure, tweaking only the prose:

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

/**
 * Stateful parser for DECSET / DECRESET mouse-reporting escape sequences.
 *
 * Feed byte ranges in via [parse]; the parser maintains cross-call state so
 * that a sequence split across two buffers (e.g. `\u001B[?1` then `000h`) still
 * resolves. Whenever the derived [MouseReportingState] changes, [onStateChange]
 * is invoked with the new state.
 *
 * The parser never modifies the input buffer — bytes pass through to the
 * terminal emulator unchanged.
 */
class MouseSequenceParser(
    private val onStateChange: (MouseReportingState) -> Unit
) {
```

Phase 4 equivalent: rename class to `AltScreenParser`, rename callback signature to `(Boolean) -> Unit`, replace KDoc mention of `MouseReportingState` with "alternate-screen buffer state", mention tracked modes `1049 / 1047 / 47`.

**Phase enum declaration** (MouseSequenceParser.kt:35-41) — COPY VERBATIM (same 5-state machine):

```kotlin
private enum class Phase {
    NORMAL, // waiting for ESC
    AFTER_ESC, // saw ESC (0x1B), waiting for '['
    AFTER_CSI, // saw ESC[, waiting for '?' or first parameter byte
    IN_PRIVATE, // in a private-mode CSI (ESC[?...), collecting params
    IN_PUBLIC // in a non-private CSI (ESC[...) — ignored but tracked
}
```

**Backing field declarations** (MouseSequenceParser.kt:43-53) — mirror the shape; swap the tracked mode flags:

```kotlin
private var phase: Phase = Phase.NORMAL
private val paramBuffer: StringBuilder = StringBuilder()

// Active legacy-mode flags (1000/1002/1003). Enabled(X11_NORMAL) if any is set.
private var legacyActive: Boolean = false

// SGR extended encoding flag (1006).
private var sgrActive: Boolean = false

// Last state emitted to the callback; used to suppress duplicate emissions.
private var lastEmitted: MouseReportingState = MouseReportingState.Disabled
```

Phase 4 equivalent:

```kotlin
private var phase: Phase = Phase.NORMAL
private val paramBuffer: StringBuilder = StringBuilder()

private var mode1049: Boolean = false
private var mode1047: Boolean = false
private var mode47: Boolean = false
private var lastEmitted: Boolean = false
```

**Core byte-pump `parse(...)` method** (MouseSequenceParser.kt:55-111) — COPY VERBATIM (state machine is identical — only `handlePrivateFinal` diverges):

```kotlin
/**
 * Scan [length] bytes from [buffer] starting at [offset] for DECSET/DECRESET
 * sequences and update the tracked state. Safe to call with zero-length
 * ranges and across buffer boundaries.
 */
fun parse(buffer: ByteArray, offset: Int, length: Int) {
    if (length <= 0) return
    val end = offset + length
    var i = offset
    while (i < end) {
        val b = buffer[i].toInt() and 0xFF
        when (phase) {
            Phase.NORMAL -> if (b == ESC) phase = Phase.AFTER_ESC

            Phase.AFTER_ESC -> phase = if (b == CSI_OPEN) Phase.AFTER_CSI else Phase.NORMAL

            Phase.AFTER_CSI -> {
                paramBuffer.setLength(0)
                when {
                    b == PRIVATE_MARKER -> phase = Phase.IN_PRIVATE

                    isParamByte(b) -> {
                        paramBuffer.append(b.toChar())
                        phase = Phase.IN_PUBLIC
                    }

                    isFinalByte(b) -> phase = Phase.NORMAL

                    else -> phase = Phase.IN_PUBLIC
                }
            }

            Phase.IN_PRIVATE -> {
                when {
                    isFinalByte(b) -> {
                        handlePrivateFinal(b.toChar())
                        paramBuffer.setLength(0)
                        phase = Phase.NORMAL
                    }

                    isParamByte(b) -> paramBuffer.append(b.toChar())
                    // Intermediate bytes (0x20..0x2F) are not used by DECSET/DECRESET;
                    // if one shows up we stay in IN_PRIVATE until the final byte,
                    // but we do not treat it as a parameter.
                }
            }

            Phase.IN_PUBLIC -> {
                if (isFinalByte(b)) {
                    paramBuffer.setLength(0)
                    phase = Phase.NORMAL
                }
            }
        }
        i++
    }
}
```

**`handlePrivateFinal` + `applyDecset` / `applyDecreset` / `emitCurrentState` pattern** (MouseSequenceParser.kt:113-168) — structural COPY; swap the mode-number `when` branches and replace the `MouseReportingState` derivation with a simple `Boolean` OR-fold:

```kotlin
// ORIGINAL (MouseSequenceParser.kt:113-120)
private fun handlePrivateFinal(finalChar: Char) {
    val params = parseParams(paramBuffer) ?: return
    when (finalChar) {
        'h' -> applyDecset(params)
        'l' -> applyDecreset(params)
        else -> { /* Not a set/reset — ignore */ }
    }
}

// ORIGINAL (MouseSequenceParser.kt:122-138)
private fun applyDecset(params: IntArray) {
    var changed = false
    for (mode in params) {
        when (mode) {
            1000, 1002, 1003 -> if (!legacyActive) {
                legacyActive = true
                changed = true
            }

            1006 -> if (!sgrActive) {
                sgrActive = true
                changed = true
            }
        }
    }
    if (changed) emitCurrentState()
}
```

Phase 4 `applyDecset` — three independent booleans, same per-flag guarded mutation:

```kotlin
private fun applyDecset(params: IntArray) {
    var changed = false
    for (mode in params) {
        when (mode) {
            1049 -> if (!mode1049) { mode1049 = true; changed = true }
            1047 -> if (!mode1047) { mode1047 = true; changed = true }
            47   -> if (!mode47)   { mode47   = true; changed = true }
        }
    }
    if (changed) emitCurrentState()
}
```

**`emitCurrentState` dedup pattern** (MouseSequenceParser.kt:158-168):

```kotlin
private fun emitCurrentState() {
    val next: MouseReportingState = when {
        sgrActive -> MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        legacyActive -> MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        else -> MouseReportingState.Disabled
    }
    if (next != lastEmitted) {
        lastEmitted = next
        onStateChange(next)
    }
}
```

Phase 4 equivalent (simple OR-fold):

```kotlin
private fun emitCurrentState() {
    val next = mode1049 || mode1047 || mode47
    if (next != lastEmitted) {
        lastEmitted = next
        onStateChange(next)
    }
}
```

**`parseParams` helper + companion constants** (MouseSequenceParser.kt:170-209) — COPY VERBATIM. These are protocol-grammar helpers with no mode-specific content:

```kotlin
private fun parseParams(buf: StringBuilder): IntArray? {
    if (buf.isEmpty()) return null
    val out = mutableListOf<Int>()
    var cur = 0
    var hasDigit = false
    var i = 0
    while (i < buf.length) {
        val c = buf[i]
        when {
            c in '0'..'9' -> {
                cur = cur * 10 + (c.code - '0'.code)
                hasDigit = true
            }

            c == ';' -> {
                if (hasDigit) out.add(cur)
                cur = 0
                hasDigit = false
            }

            else -> return null
        }
        i++
    }
    if (hasDigit) out.add(cur)
    return if (out.isEmpty()) null else out.toIntArray()
}

private companion object {
    const val ESC: Int = 0x1B
    const val CSI_OPEN: Int = 0x5B // '['
    const val PRIVATE_MARKER: Int = 0x3F // '?'

    fun isParamByte(b: Int): Boolean = b in 0x30..0x3F // 0-9 : ; < = > ?
    fun isFinalByte(b: Int): Boolean = b in 0x40..0x7E // @ .. ~
}
```

**Gotchas carried forward from Phase 2:**
- `private enum class Phase` — note the `private` modifier is critical; ktlint (standard rule set) does not flag but keeping it private matches the analog exactly.
- `isParamByte` / `isFinalByte` / `ESC` / `CSI_OPEN` / `PRIVATE_MARKER` live in a `private companion object` — do NOT promote these to file-level; they are intentionally scoped to the parser.
- The `else -> { /* Not a set/reset — ignore */ }` comment in `handlePrivateFinal` is ktlint-idiomatic for exhaustive-looking `when` branches — keep the inline comment style.
- Always test the "split across two parse calls" resumption path — Phase 2 has a dedicated test for this (see next section).

---

### `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` (unit test)

**Analog:** `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` (entire file — 197 lines)

**License header, imports, and test-harness helper** (MouseSequenceParserTest.kt:1-31):

```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * ...
 */

package org.connectbot.service

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class MouseSequenceParserTest {

    private val events = mutableListOf<MouseReportingState>()
    private val parser = MouseSequenceParser { events.add(it) }

    private fun feed(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        parser.parse(bytes, 0, bytes.size)
    }
```

Phase 4 equivalent — `events: MutableList<Boolean>`, parser is `AltScreenParser { events.add(it) }`.

**Canonical test cases to mirror one-for-one** (MouseSequenceParserTest.kt:33-196):

Copy these ~15 test templates into Phase 4, substituting mode numbers and the `Boolean` emission type:

```kotlin
@Test
fun `DECSET 1000 transitions to Enabled X11_NORMAL`() {
    feed("\u001B[?1000h")
    assertThat(events).containsExactly(
        MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    )
}

// ...

@Test
fun `sequence split across two parse calls still resolves`() {
    feed("\u001B[?1")
    assertThat(events).isEmpty()
    feed("000h")
    assertThat(events).containsExactly(
        MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    )
}

@Test
fun `ESC split from rest of sequence still resolves`() {
    feed("\u001B")
    feed("[?1006h")
    assertThat(events).containsExactly(
        MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    )
}

@Test
fun `plain text does not trigger any state change`() {
    feed("hello world\n")
    assertThat(events).isEmpty()
}

@Test
fun `non-private CSI ending in h does not trigger`() {
    // ESC[4h is a public mode set (IRM insert mode) — must NOT be treated as DECSET
    feed("\u001B[4h")
    assertThat(events).isEmpty()
}

@Test
fun `unrelated private modes are ignored`() {
    // ESC[?25h enables cursor visibility — not a mouse mode
    feed("\u001B[?25h")
    assertThat(events).isEmpty()
}

@Test
fun `redundant DECSET 1000 does not re-emit`() {
    feed("\u001B[?1000h")
    feed("\u001B[?1000h")
    assertThat(events).containsExactly(
        MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    )
}

@Test
fun `parser respects offset and length bounds`() {
    val prefix = "garbage".toByteArray(Charsets.ISO_8859_1)
    val seq = "\u001B[?1006h".toByteArray(Charsets.ISO_8859_1)
    val suffix = "trailer".toByteArray(Charsets.ISO_8859_1)
    val combined = prefix + seq + suffix
    parser.parse(combined, prefix.size, seq.size)
    assertThat(events).containsExactly(
        MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    )
}
```

**Phase 4 test matrix** (derive from CONTEXT.md §"Specific Ideas → Alt-screen DECSET byte recipes"):
- DECSET 1049 → emits `true`
- DECSET 1047 → emits `true`
- DECSET 47 → emits `true`
- DECRESET 1049 after DECSET 1049 → emits `false`
- OR-fold: enter 1049, enter 1047, exit 1049 (1047 still set) → stays `true` after exit
- Split across buffers (`1B 5B 3F 31` then `30 34 39 68`) → emits `true` on second parse
- ESC split from rest of sequence → resolves
- Plain text → no emission
- Non-private CSI ending in `h` (public mode) → no emission
- Unrelated private mode (e.g., `?25h` cursor visibility) → no emission
- Redundant DECSET → does not re-emit
- DECRESET when already disabled → does not emit
- Offset/length bounds honored
- Combined in one sequence: `\u001B[?1049;1047h` → single `true` emission

**Gotchas:**
- Use `Charsets.ISO_8859_1` for `toByteArray()` — the raw-byte input needs 1:1 char-to-byte mapping and UTF-8 would mangle byte values ≥ 0x80. This is the Phase 2 convention at `MouseSequenceParserTest.kt:29`.
- Use `assertThat(events).containsExactly(...)` from AssertJ — matches Phase 2 style. Do NOT use JUnit's `assertEquals`.
- Test class must be `public` (default Kotlin visibility) — no `internal` — JUnit 4 discovery needs it.
- No Robolectric, no `@RunWith` — pure JVM tests.

---

### `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` (MODIFIED — add wheel)

**Analog:** Itself (existing 140-line file is the template for its own extension).

**Current `MouseButton` enum — INSERT POINT** (MouseEventEncoder.kt:20-27):

```kotlin
/**
 * Mouse button identifier for click events. Modifier bits (4 = Shift, 8 = Meta,
 * 16 = Ctrl) are reserved for future phases and not used in v1.
 */
enum class MouseButton(val code: Int) {
    /** Primary / left button — Cb = 0 in both X11 NORMAL and SGR EXTENDED. */
    LEFT(0)
}
```

Phase 4 modification — add two entries, keep the KDoc style:

```kotlin
enum class MouseButton(val code: Int) {
    /** Primary / left button — Cb = 0 in both X11 NORMAL and SGR EXTENDED. */
    LEFT(0),

    /** Wheel up — Cb = 64 in both X11 NORMAL and SGR EXTENDED (xterm convention). */
    WHEEL_UP(64),

    /** Wheel down — Cb = 65 in both X11 NORMAL and SGR EXTENDED (xterm convention). */
    WHEEL_DOWN(65)
}
```

**Existing `encodeX11` — verification that no change is needed** (MouseEventEncoder.kt:73-94):

```kotlin
private fun encodeX11(
    button: MouseButton,
    row: Int,
    col: Int,
    eventType: MouseEventType
): ByteArray {
    // CSI M Cb Cx Cy — each byte = value + 32, 1-based coords, max 223 per D-08.
    val cb = when (eventType) {
        MouseEventType.PRESS -> button.code
        MouseEventType.RELEASE -> X11_RELEASE_BUTTON
    }
    val cx = col.coerceIn(1, 223)
    val cy = row.coerceIn(1, 223)
    return byteArrayOf(
        ESC.toByte(),
        CSI_OPEN.toByte(),
        X11_FINAL_M,
        (cb + X11_COORD_OFFSET).toByte(),
        (cx + X11_COORD_OFFSET).toByte(),
        (cy + X11_COORD_OFFSET).toByte()
    )
}
```

**Critical insight for planner:** `button.code` is already used directly — passing `MouseButton.WHEEL_UP` (code 64) with `MouseEventType.PRESS` yields `cb = 64` without any code change. No branch tweak needed. `X11_RELEASE_BUTTON = 3` is only applied when `eventType == RELEASE`, which wheels never do. Wheel encoding in X11 "just works" when callers pass PRESS.

**Existing `encodeSgr` — already parameterized on `button.code`** (MouseEventEncoder.kt:96-110):

```kotlin
private fun encodeSgr(
    button: MouseButton,
    row: Int,
    col: Int,
    eventType: MouseEventType
): ByteArray {
    // CSI < Cb ; Cx ; Cy [Mm] — Cb same for press/release; M=press, m=release.
    // No coord clamping for SGR (D-08) — coordinates are encoded as decimal digits.
    val terminator = when (eventType) {
        MouseEventType.PRESS -> 'M'
        MouseEventType.RELEASE -> 'm'
    }
    val body = "\u001B[<${button.code};$col;$row$terminator"
    return body.toByteArray(Charsets.ISO_8859_1)
}
```

**No change needed to `encodeSgr`** — `${button.code}` in the string template already generalizes to `64` / `65` when callers pass wheel buttons. Wheels always use `M` terminator (press-only).

**New `encodeWheelEvent` top-level helper — INSERT POINT: after `encodeClickPair` (MouseEventEncoder.kt:130-139, bottom of file):**

```kotlin
// EXISTING ANALOG (MouseEventEncoder.kt:120-139):
/**
 * Encode a paired left-click (press + release) at the given 1-based [row]/[col]
 * for the current mouse reporting [state]. Returns null when reporting is
 * [MouseReportingState.Disabled] so callers can gate without an extra branch.
 *
 * Per RESEARCH.md Pitfall 7 the press and release bytes are concatenated so
 * they can be shipped as a single `TransportOperation.WriteData` — remote apps
 * must see them back-to-back to avoid registering a "button held" state.
 */
fun encodeClickPair(row: Int, col: Int, state: MouseReportingState): ByteArray? {
    if (state !is MouseReportingState.Enabled) return null
    val press = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, MouseEventType.PRESS, state.encoding
    )
    val release = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, MouseEventType.RELEASE, state.encoding
    )
    return press + release
}
```

Phase 4 addition (place directly after `encodeClickPair`, same file):

```kotlin
/**
 * Encode a single mouse wheel event at the given 1-based [row]/[col] for the
 * current mouse reporting [state]. Wheel events are press-only (xterm spec —
 * no release counterpart). [direction] must be [MouseButton.WHEEL_UP] or
 * [MouseButton.WHEEL_DOWN]; other buttons throw [IllegalArgumentException].
 *
 * Returns null when reporting is [MouseReportingState.Disabled] so callers can
 * gate without an extra branch — matches the [encodeClickPair] null-gate
 * contract.
 */
fun encodeWheelEvent(
    direction: MouseButton,
    row: Int,
    col: Int,
    state: MouseReportingState
): ByteArray? {
    require(direction == MouseButton.WHEEL_UP || direction == MouseButton.WHEEL_DOWN) {
        "encodeWheelEvent requires WHEEL_UP or WHEEL_DOWN, got $direction"
    }
    if (state !is MouseReportingState.Enabled) return null
    return MouseEventEncoder.encodeClick(
        direction, row, col, MouseEventType.PRESS, state.encoding
    )
}
```

**Gotchas:**
- Do NOT change `object MouseEventEncoder` to have any wheel-specific private method — reuse `encodeClick` which already dispatches correctly.
- `require(...)` with a lambda message is the Kotlin stdlib idiom; AssertJ-adjacent tests can catch `IllegalArgumentException` cleanly.
- Keep `encodeWheelEvent` as a file-level function (not inside `object MouseEventEncoder`) to mirror `encodeClickPair` placement (MouseEventEncoder.kt:130).
- License header is already at the top of the file — do not duplicate.

---

### `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` (MODIFIED — add wheel tests)

**Analog:** Itself (existing 138-line file is the template).

**Existing helper + test style — INSERT POINT: add new `@Test` methods at the bottom (after line 137):**

```kotlin
// EXISTING HELPER (MouseEventEncoderTest.kt:23-33):
class MouseEventEncoderTest {

    private fun encode(
        row: Int,
        col: Int,
        eventType: MouseEventType,
        encoding: MouseEncodingFormat
    ): ByteArray = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, eventType, encoding
    )
```

**Existing X11 byte-exact fixture style** (MouseEventEncoderTest.kt:34-38):

```kotlin
@Test
fun `X11_NORMAL PRESS at col=5 row=3 emits ESC bracket M SP percent hash`() {
    assertThat(encode(3, 5, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
        .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x25, 0x23))
}
```

**Existing SGR fixture style** (MouseEventEncoderTest.kt:46-50):

```kotlin
@Test
fun `SGR_EXTENDED PRESS at col=5 row=3 emits ESC bracket lt 0 semi 5 semi 3 M`() {
    assertThat(encode(3, 5, MouseEventType.PRESS, MouseEncodingFormat.SGR_EXTENDED))
        .isEqualTo("\u001B[<0;5;3M".toByteArray(Charsets.ISO_8859_1))
}
```

**Existing X11 clamp test style** (MouseEventEncoderTest.kt:76-80):

```kotlin
@Test
fun `X11_NORMAL PRESS at col=223 row=223 emits max coords 0xFF 0xFF`() {
    assertThat(encode(223, 223, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
        .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0xFF.toByte(), 0xFF.toByte()))
}
```

**Existing null-gate test style** (MouseEventEncoderTest.kt:106-110):

```kotlin
@Test
fun `encodeClickPair returns null when state is Disabled`() {
    assertThat(encodeClickPair(row = 3, col = 5, state = MouseReportingState.Disabled))
        .isNull()
}
```

**Phase 4 new tests to add** (derive fixture bytes from CONTEXT.md §"Wheel encoding byte recipes"):

```kotlin
// Planner: add these after line 137, mirroring the fixture style above.

@Test
fun `encodeWheelEvent WHEEL_DOWN at col=5 row=10 SGR emits correct bytes`() {
    val result = encodeWheelEvent(
        direction = MouseButton.WHEEL_DOWN,
        row = 10,
        col = 5,
        state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    )
    assertThat(result).isEqualTo("\u001B[<65;5;10M".toByteArray(Charsets.ISO_8859_1))
}

@Test
fun `encodeWheelEvent WHEEL_UP at col=1 row=1 SGR emits correct bytes`() {
    val result = encodeWheelEvent(
        direction = MouseButton.WHEEL_UP,
        row = 1,
        col = 1,
        state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    )
    assertThat(result).isEqualTo("\u001B[<64;1;1M".toByteArray(Charsets.ISO_8859_1))
}

@Test
fun `encodeWheelEvent WHEEL_DOWN at col=5 row=10 X11 emits correct bytes`() {
    val result = encodeWheelEvent(
        direction = MouseButton.WHEEL_DOWN,
        row = 10,
        col = 5,
        state = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    )
    // Cb=65+32=0x61, col=5+32=0x25, row=10+32=0x2A
    assertThat(result).isEqualTo(
        byteArrayOf(0x1B, 0x5B, 0x4D, 0x61, 0x25, 0x2A)
    )
}

@Test
fun `encodeWheelEvent X11 clamps col=300 row=300 to 223`() {
    val result = encodeWheelEvent(
        direction = MouseButton.WHEEL_DOWN,
        row = 300,
        col = 300,
        state = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
    )
    assertThat(result).isEqualTo(
        byteArrayOf(0x1B, 0x5B, 0x4D, 0x61, 0xFF.toByte(), 0xFF.toByte())
    )
}

@Test
fun `encodeWheelEvent returns null when state is Disabled`() {
    val result = encodeWheelEvent(
        direction = MouseButton.WHEEL_UP,
        row = 5,
        col = 5,
        state = MouseReportingState.Disabled
    )
    assertThat(result).isNull()
}

@Test(expected = IllegalArgumentException::class)
fun `encodeWheelEvent throws when direction is LEFT`() {
    encodeWheelEvent(
        direction = MouseButton.LEFT,
        row = 5,
        col = 5,
        state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
    )
}
```

**Gotchas:**
- Test names use backtick-quoted spaces — project convention for readability.
- `byteArrayOf(...)` for X11 (raw bytes); `"...".toByteArray(Charsets.ISO_8859_1)` for SGR (ASCII-safe digits).
- Use `@Test(expected = IllegalArgumentException::class)` for the `require(...)` enforcement test — matches JUnit 4 idiom used throughout the project.
- Do NOT delete or modify any existing tests — Phase 3 D-11 / D-09 lock them in.

---

### `app/src/main/java/org/connectbot/service/WheelDirection.kt` (NEW — if planner keeps separate file)

**Analog:** `MouseButton` enum declaration at `MouseEventEncoder.kt:24-27` or `MouseEncodingFormat` at `MouseReportingState.kt:23-29`.

**Reference (`MouseReportingState.kt:20-29`):**

```kotlin
/**
 * Encoding format for mouse events selected by the remote application via DECSET.
 */
enum class MouseEncodingFormat {
    /** Legacy X11 encoding (DECSET 1000 / 1002 / 1003 without 1006). */
    X11_NORMAL,

    /** SGR extended encoding (DECSET 1006). */
    SGR_EXTENDED
}
```

Phase 4 equivalent:

```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * ... [same 16-line license header] ...
 */

package org.connectbot.service

/**
 * Direction of a mouse wheel gesture forwarded to the remote application.
 * Maps 1:1 to [MouseButton.WHEEL_UP] and [MouseButton.WHEEL_DOWN] at the
 * encoder boundary; kept as a public UI-facing enum so callers do not need
 * to import [MouseButton] internals.
 */
enum class WheelDirection {
    /** Scroll wheel rotated up (content scrolls up, earlier lines revealed). */
    UP,

    /** Scroll wheel rotated down (content scrolls down, later lines revealed). */
    DOWN
}
```

**Gotchas:**
- License header mandatory (ErrorProne + Spotless check).
- Public enum (no `internal` / `private`) — UI layer imports this.
- Single-concept file matches `MouseReportingState.kt` / `MouseButton` precedent.

---

### `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (MODIFIED — StateFlow + bridge method + setter)

**Analog:** Three patterns within the same file.

**Pattern 1: StateFlow backing field + public view** (TerminalBridge.kt:169-178):

```kotlin
private val _mouseReportingState =
    MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)

/**
 * Current mouse reporting state requested by the remote application.
 * `Disabled` until a DECSET escape sequence enables mouse reporting.
 * Updated by [Relay] as it parses incoming bytes.
 */
val mouseReportingState: StateFlow<MouseReportingState> =
    _mouseReportingState.asStateFlow()
```

**INSERT POINT: directly after line 178** (i.e., after `_mouseReportingState.asStateFlow()`):

```kotlin
private val _alternateScreenActive = MutableStateFlow(false)

/**
 * Whether the remote application is currently using the alternate screen
 * buffer (DECSET 1049 / 1047 / 47). `false` until a DECSET escape sequence
 * enables an alternate-screen mode. Updated by [Relay] as it parses incoming
 * bytes.
 *
 * Read by the UI layer to gate scroll-gesture forwarding — wheel events are
 * only sent to the remote when this AND [mouseReportingState] are `Enabled`.
 */
val alternateScreenActive: StateFlow<Boolean> = _alternateScreenActive.asStateFlow()
```

**Pattern 2: `internal` setter invoked by Relay** (TerminalBridge.kt:1075-1084):

```kotlin
/**
 * Update the tracked mouse reporting state. Invoked by [Relay] when it
 * detects DECSET/DECRESET escape sequences in the incoming byte stream.
 *
 * `internal` visibility keeps this confined to the service package — UI
 * code should only read `mouseReportingState`, never write to it.
 */
internal fun updateMouseReportingState(state: MouseReportingState) {
    _mouseReportingState.value = state
}
```

**INSERT POINT: directly after line 1084** (before the `companion object` at line 1086):

```kotlin
/**
 * Update the tracked alternate-screen-buffer state. Invoked by [Relay] when
 * it detects DECSET/DECRESET 1049 / 1047 / 47 sequences.
 *
 * `internal` visibility keeps this confined to the service package — UI
 * code should only read `alternateScreenActive`, never write to it.
 */
internal fun updateAlternateScreenActive(active: Boolean) {
    _alternateScreenActive.value = active
}
```

**Pattern 3: bridge send method** (TerminalBridge.kt:532-548):

```kotlin
/**
 * Send a mouse left-click (press + release) at the given 1-based [row]/[col]
 * to the remote application, using the encoding currently enabled via DECSET.
 * No-op when the remote has not enabled mouse reporting.
 *
 * Press and release ship as a single [TransportOperation.WriteData] so the
 * remote app sees them back-to-back with no "button-held" gap (see Phase 3
 * RESEARCH.md Pitfall 7).
 */
fun sendMouseClick(row: Int, col: Int) {
    val state = _mouseReportingState.value
    Timber.d("sendMouseClick row=%d col=%d state=%s", row, col, state::class.simpleName)
    val bytes = encodeClickPair(row, col, state) ?: return
    transportOperations.trySend(
        TransportOperation.WriteData(bytes)
    )
}
```

**INSERT POINT: directly after line 548** (before `requestOpenTextInput()` at line 554):

```kotlin
/**
 * Send a mouse wheel event at the given 1-based [row]/[col] to the remote
 * application, using the encoding currently enabled via DECSET. No-op unless
 * BOTH mouse reporting is enabled AND the remote is on the alternate screen
 * buffer — main-screen wheel forwarding would break MOUSE-06 (termlib
 * handles scrollback scroll natively on the main screen).
 *
 * Wheel events are press-only (xterm convention — no release counterpart).
 */
fun sendMouseWheel(direction: WheelDirection, row: Int, col: Int) {
    val state = _mouseReportingState.value
    val altScreen = _alternateScreenActive.value
    Timber.d(
        "sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s",
        direction, row, col, state::class.simpleName, altScreen
    )
    if (!altScreen) return
    val button = when (direction) {
        WheelDirection.UP -> MouseButton.WHEEL_UP
        WheelDirection.DOWN -> MouseButton.WHEEL_DOWN
    }
    val bytes = encodeWheelEvent(button, row, col, state) ?: return
    transportOperations.trySend(
        TransportOperation.WriteData(bytes)
    )
}
```

**Imports already present in TerminalBridge.kt:1-59** (reuse; no new imports):
- `kotlinx.coroutines.flow.MutableStateFlow` (line 34)
- `kotlinx.coroutines.flow.StateFlow` (line 36)
- `kotlinx.coroutines.flow.asStateFlow` (line 38)
- `timber.log.Timber` (line 55)

**Imports to ADD (package-local `org.connectbot.service`, no explicit import needed):**
- `WheelDirection` (service-package sibling — no import if in same package)
- `encodeWheelEvent` (top-level function in same package — no import)
- `MouseButton` (same package — no import)

**Gotchas:**
- `internal` visibility on `updateAlternateScreenActive` — PHASE 2 ESTABLISHED THIS PATTERN AT LINE 1082. Do not make it `public`. UI tests that need to inject state must use a separate test hook or the Relay.
- `_alternateScreenActive` (leading underscore) — ktlint rule `property-naming` is DISABLED for backing properties in this project (see CLAUDE.md §"Naming Patterns"). This pattern is already used at line 169 for `_mouseReportingState`.
- Timber log format follows the Phase 3 template exactly — `%s` for class.simpleName, `%d` for ints, stable field order for smoke-matrix grep.
- `transportOperations.trySend(TransportOperation.WriteData(bytes))` — this is the ONLY write path. Do NOT call `transport.write(...)` directly from the bridge thread (Phase 3 D-10/D-11 hard constraint).
- The gate order inside `sendMouseWheel`: log FIRST (so failed gates still show up in logcat), then gate. This matches Phase 3's `sendMouseClick` which logs before the `encodeClickPair` null-check.

---

### `app/src/main/java/org/connectbot/service/Relay.kt` (MODIFIED — additive parser wiring)

**Analog:** Existing `mouseSequenceParser` wiring within the same file (two call sites — field declaration + parse call).

**Pattern 1: Parser field declaration** (Relay.kt:56-58):

```kotlin
private val mouseSequenceParser = MouseSequenceParser { newState ->
    bridge.updateMouseReportingState(newState)
}
```

**INSERT POINT: directly after line 58** (before `sourceBuffer` at line 60):

```kotlin
private val altScreenParser = AltScreenParser { active ->
    bridge.updateAlternateScreenActive(active)
}
```

**Pattern 2: Parse call on the inbound byte pipeline** (Relay.kt:128-139):

```kotlin
if (bytesRead == -1) {
    endOfInput = true
} else {
    // Scan the newly-read bytes for DECSET/DECRESET mouse-mode sequences
    // BEFORE they are decoded and passed to the terminal emulator. The parser
    // does not mutate the buffer — bytes are forwarded unchanged.
    if (bytesRead > 0) {
        mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)
    }
    // Advance position to reflect new data
    sourceBuffer.position(offset + bytesRead)
}
```

**INSERT POINT: inside the same `if (bytesRead > 0)` block at line 134**, directly after line 135:

```kotlin
if (bytesRead > 0) {
    mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)
    altScreenParser.parse(sourceBuffer.array(), offset, bytesRead)
}
```

**Gotchas:**
- Both parsers run on the SAME byte range, in sequence, BEFORE the charset decoder. Do not reorder.
- The `// Scan the newly-read bytes...` comment applies to both parsers — planner may generalize it to "DECSET/DECRESET private-mode sequences (mouse reporting + alternate screen)".
- Neither parser mutates the buffer (both treat it as read-only). The `sourceBuffer.position(...)` advance on line 138 is untouched.
- Do NOT add error handling around the parse calls — parsers are infallible by contract (they silently ignore malformed bytes). Phase 2 established this.

---

### `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (MODIFIED — sibling scroll pointerInput)

**Analog:** Phase 3 tap `pointerInput` at `ConsoleScreen.kt:508-564` (same outer Box).

**Existing StateFlow observer declarations** (ConsoleScreen.kt:492-495) — INSERT POINT for the new observer:

```kotlin
// Observe font size changes for reactive updates
val fontSize by bridge.fontSizeFlow.collectAsState()
// Observe mouse reporting state so tap handler can gate on DECSET (Phase 3)
val mouseReportingState by bridge.mouseReportingState.collectAsState()
val density = LocalDensity.current
```

**INSERT POINT: directly after line 494**, before `val density = LocalDensity.current`:

```kotlin
// Observe alternate-screen state so scroll handler can gate on DECSET 1049/1047/47 (Phase 4)
val alternateScreenActive by bridge.alternateScreenActive.collectAsState()
```

**Existing tap `pointerInput` on outer Box** (ConsoleScreen.kt:508-564) — the NEW sibling scroll `pointerInput` chains on the SAME Box:

```kotlin
// Outer pointerInput captures taps for mouse forwarding (Phase 3 D-01).
// When mouse reporting is Enabled we consume the down event on the
// Initial pass so termlib's inner awaitFirstDown (requireUnconsumed = true)
// skips the gesture — this prevents termlib's 500ms long-press timer from
// engaging its selection magnifier when the user just means to tap.
// We then use an extended 1s tap window so a slightly-long tap still
// registers as a click. When Disabled, we don't consume — termlib's
// selection + drag gestures work as before.
Box(
    modifier = Modifier
        .fillMaxSize()
        .pointerInput(bridge, mouseReportingState) {
            val tapWindowMs = 1000L
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val state = mouseReportingState
                val enabled = state is MouseReportingState.Enabled
                val pass =
                    if (enabled) PointerEventPass.Initial else PointerEventPass.Main
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = pass
                )
                if (enabled) down.consume()
                val timeoutMs =
                    if (enabled) tapWindowMs else viewConfiguration.longPressTimeoutMillis
                val up = withTimeoutOrNull(timeoutMs) {
                    waitForUpOrCancellation(pass)
                } ?: return@awaitEachGesture
                val movedX = up.position.x - down.position.x
                val movedY = up.position.y - down.position.y
                val distance =
                    kotlin.math.sqrt(movedX * movedX + movedY * movedY)
                if (distance >= slop) return@awaitEachGesture
                if (enabled) {
                    up.consume()
                    val metrics = computeCellMetrics(
                        fontResult.typeface,
                        fontSize,
                        density
                    )
                    val dims = bridge.terminalEmulator.dimensions
                    val (row, col) = pixelToCell(
                        up.position.x,
                        up.position.y,
                        metrics,
                        dims.rows,
                        dims.columns
                    )
                    bridge.sendMouseClick(row, col)
                }
                // Always reset title-bar + keyboard timers on any
                // confirmed tap (D-02 — preserve UX invariant
                // regardless of mouse-reporting gate state).
                handleTerminalInteraction()
            }
        }
) {
    Terminal(...)
}
```

**INSERT POINT: chain a SECOND `.pointerInput(...)` modifier on the same Box.** Recommended ordering per RESEARCH.md: add AFTER the tap modifier (Compose dispatches to every modifier regardless of order). Line 564 is the closing brace of the tap `.pointerInput { ... }`; insert directly before the `)` on line 565:

```kotlin
.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) {
    // Sibling pointerInput captures vertical drag for mouse wheel forwarding
    // (Phase 4 D-04). Only installs the gesture loop body when BOTH mouse
    // reporting is Enabled AND the remote is on the alternate screen; otherwise
    // the drag falls through to termlib's internal Scroll GestureType (MOUSE-06).
    val state = mouseReportingState
    if (state !is MouseReportingState.Enabled || !alternateScreenActive) {
        return@pointerInput
    }
    val metrics = computeCellMetrics(fontResult.typeface, fontSize, density)
    val cellHeightPx = metrics.cellHeightPx
    val dims = bridge.terminalEmulator.dimensions
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial
        )
        down.consume()
        var accumulatedDy = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: break
            if (!change.pressed) break
            accumulatedDy += change.positionChange().y
            while (accumulatedDy >= cellHeightPx) {
                val (row, col) = pixelToCell(
                    change.position.x,
                    change.position.y,
                    metrics,
                    dims.rows,
                    dims.columns
                )
                bridge.sendMouseWheel(WheelDirection.UP, row, col)
                accumulatedDy -= cellHeightPx
            }
            while (accumulatedDy <= -cellHeightPx) {
                val (row, col) = pixelToCell(
                    change.position.x,
                    change.position.y,
                    metrics,
                    dims.rows,
                    dims.columns
                )
                bridge.sendMouseWheel(WheelDirection.DOWN, row, col)
                accumulatedDy += cellHeightPx
            }
            change.consume()
        }
    }
}
```

**New imports required in ConsoleScreen.kt** (add to the import block at lines 32-101; maintain alphabetical order within group):

```kotlin
import androidx.compose.ui.input.pointer.positionChange
// WheelDirection, MouseReportingState, computeCellMetrics, pixelToCell, MouseButton
// — all already available from org.connectbot.service (package likely already imported)
```

Verify via Grep — `computeCellMetrics` and `pixelToCell` already imported in Phase 3 (they appear on lines 544 and 550).

**Existing imports already present** (ConsoleScreen.kt:32, 100, 101):
- `androidx.compose.foundation.gestures.awaitEachGesture`
- `androidx.compose.ui.input.pointer.PointerEventPass`
- `androidx.compose.ui.input.pointer.pointerInput`

**Gotchas:**
- The `pointerInput` key list `(bridge, mouseReportingState, alternateScreenActive, fontSize)` — ALL FOUR are required. If any is omitted, a mid-session flip (alt-screen enter/exit, font-size change) will NOT restart the gesture loop and `cellHeightPx` will go stale.
- `return@pointerInput` (not `return@awaitEachGesture`) — we want to skip BOTH the metrics computation AND the gesture loop when gates fail, so the early-return is at the OUTER lambda.
- `positionChange()` is an extension on `PointerInputChange` — the import `androidx.compose.ui.input.pointer.positionChange` must be added.
- `change.consume()` at the END of each loop iteration — this signals to termlib's inner Scroll gesture that the event is spoken for. Without it, termlib's internal scroll may engage IN ADDITION to our wheel forwarding, causing dual-scroll.
- Reset `accumulatedDy = 0f` on each `awaitFirstDown` (it is a `var` INSIDE `awaitEachGesture` — naturally reset each gesture).
- Do NOT cache `metrics` / `cellHeightPx` / `dims` across `awaitEachGesture` invocations — recompute on each outer lambda entry (keying on `fontSize` handles this via block restart).
- Use `PointerEventPass.Initial` for both `awaitFirstDown` and `awaitPointerEvent` — matches Phase 3 D-01 precedent. This preempts termlib's Main-pass handler.
- The existing tap loop uses `viewConfiguration.touchSlop` to distinguish tap from drag — it will NOT fire on a drag (Phase 3 guarantee). The scroll loop therefore does not need to "fight" the tap loop; they are grammar-compatible.

---

### `app/src/test/manual/phase-04-mouse-scroll-smoke.md` (NEW)

**Analog:** `app/src/test/manual/phase-03-mouse-click-smoke.md` (entire 51-line file).

**Header pattern** (phase-03-mouse-click-smoke.md:1-7):

```markdown
# Phase 3 Manual Smoke Test — Touch Click Forwarding

**Requirement coverage:** MOUSE-01 (end-to-end regression), MOUSE-07 (app compatibility — tmux / vim / nano / mc).
**Preconditions:** Debug APK built from the Phase 3 branch installed on a PHYSICAL Android device (not an emulator — touch-event timing differs). Linux SSH host reachable with `bash`, `tmux`, `vim`, `nano`, `mc` installed. ConnectBot host profile created and known-working.

**Observability:** The bridge logs `Timber.d("sendMouseClick row=%d col=%d state=%s", row, col, state::class.simpleName)` on every outer-onTap invocation. Run `adb logcat -v time | grep -E "(sendMouseClick|ConnectBot)"` in one terminal window while testing.
```

Phase 4 — swap Phase 3 → Phase 4, MOUSE-01/07 → MOUSE-02/05/06, `sendMouseClick` → `sendMouseWheel`.

**"How to run" block** (phase-03-mouse-click-smoke.md:8-14) — copy verbatim, renumber rows if needed.

**Matrix column layout** (phase-03-mouse-click-smoke.md:17-28):

```markdown
| # | Test | Setup | Tap Action | Expected Outcome | Logcat Expected | Result | Observations |
|---|------|-------|-----------|-----------------|----------------|--------|-------------|
| 1 | **Pitfall 1 baseline — tap reaches sendMouseClick with DECSET 1000 active** | SSH in; run `printf '\e[?1000h'` at bash prompt ... | Single tap anywhere in terminal | `sendMouseClick` Timber log appears ... | `D/... sendMouseClick row=N col=M state=Enabled` | | |
```

Phase 4 — rename "Tap Action" → "Gesture Action"; use logcat-expected `D/... sendMouseWheel dir=UP|DOWN row=N col=M state=Enabled altScreen=true`.

**Phase 4 rows** (map from CONTEXT.md §"Verification smoke tests" and §"Specifics"):

1. **Pitfall 1 baseline (MOUSE-06 regression)** — main-screen bash, swipe up; verify termlib scrollback appears, NO `sendMouseWheel` log.
2. **MOUSE-05 vim** — `vim` with `:set mouse=a`, swipe up → content follows finger; log shows `dir=UP altScreen=true`.
3. **MOUSE-05 tmux copy-mode** — tmux with `set -g mouse on`, less a long file, swipe → less engages scroll; log shows `sendMouseWheel`.
4. **MOUSE-05 nano** — `nano -m longfile.txt`, swipe → page scrolls via wheel events.
5. **MOUSE-02 natural direction** — in vim, swipe DOWN → `dir=UP` logged (wheel up = content moves up = swipe down finger). Confirms D-12 sign convention.
6. **Main-screen with DECSET 1000 active (D-13 gate correctness)** — `printf '\e[?1000h\e[?1006h'` at bash, swipe → NO `sendMouseWheel` (requires altScreen AND mouseReporting).
7. **tmux with mouse off** — tmux set -g mouse off, swipe → local scrollback (termlib behavior).
8. **State flip mid-session** — vim `:q`, verify next swipe at bash does NOT forward; re-enter vim, verify it does.
9. **Horizontal swipe in vim** — should NOT emit wheel events; `sendMouseWheel` log absent.
10. **Fast fling** — verify accumulator emits multiple events without dropped events or storm.

**Pitfall-contingency block** (phase-03-mouse-click-smoke.md:30-35) — adapt the Pitfall 1 trigger and contingency pointer to RESEARCH.md Pitfall 1 for Phase 4 (the sibling-install-gated vs modifier-composition-gated pivot).

**Sign-off block** (phase-03-mouse-click-smoke.md:42-50):

```markdown
## Sign-off

- [ ] Rows 1-9 executed on a physical device
- [ ] All rows PASS (or contingency applied and rows re-executed PASS)
- [ ] Logcat filter was active during execution
- [ ] Observations field populated for any ⚠️ PARTIAL row
- [ ] Result recorded with tester name and device / Android version

**Tester:** ___________________  **Date:** __________  **Device/Android:** __________
```

COPY VERBATIM (update row count to match Phase 4 — 9 or 10 rows).

**Gotchas:**
- Table column count must match Phase 3 exactly (8 columns) so the CI/lint rendering works.
- "PHYSICAL Android device" wording — carry forward; emulator touch timing ALSO differs for scroll flings.
- Logcat filter pattern `-E "sendMouseWheel|updateAlternateScreenActive"` — include BOTH the bridge method AND the bridge setter so state-flip rows can be validated.

---

### `app/src/androidTest/java/org/connectbot/ui/screens/console/ConsoleScreenScrollTest.kt` (REMOVED per Blocker 3 resolution — manual smoke matrix covers this)

**Status:** REMOVED. This analog was originally proposed as an OPTIONAL Compose UI Test. Per the Phase 4 checker revision (Blocker 3), the on-device manual smoke matrix in Plan 04-04 covers MOUSE-02/05/06 gate semantics exclusively (no Compose UI instrumentation test). Phase 3 precedent — the tap loop was verified entirely by manual smoke matrix without a Compose UI test — applies here. The section below is preserved for historical traceability only; do NOT create this file during execution.

**Analog (retained for reference only):** `app/src/androidTest/java/org/connectbot/HostListScreenTest.kt` (entire 90+ lines).

**License header + imports + Hilt setup** (HostListScreenTest.kt:1-47):

```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * ... [standard 16-line header] ...
 */

package org.connectbot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.connectbot.ui.screens.hostlist.HostListScreen
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class HostListScreenTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<HiltComponentActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }
```

**Phase 4 test would synthesize a vertical drag** via `composeTestRule.onNodeWithTag(...).performTouchInput { swipeUp() }` — this is Compose UI Test's drag helper.

**Note:** Synthesizing scroll on the ConsoleScreen requires a live `TerminalBridge` with mock transport. This is harder than `HostListScreen` (which is pure-UI). Planner may decide to SKIP the Compose UI test and rely on (a) unit tests for `AltScreenParser`/`MouseEventEncoder`/`sendMouseWheel`, and (b) the manual smoke matrix for the gesture integration. **Recommend skipping the androidTest unless a clear need arises** — the manual smoke matrix covers the integration, and Hilt+TerminalBridge fixturing would be substantial new infrastructure.

**Gotchas:**
- `HiltTestRunner` is configured at `app/src/androidTest/java/org/connectbot/HiltTestRunner.kt` — any new `@HiltAndroidTest` class uses this runner transparently via the build config.
- `createAndroidComposeRule<HiltComponentActivity>()` — the `HiltComponentActivity` is the project's test-friendly host (see HostListScreenTest.kt:42).
- No Mockito of Android types — use fakes or the real Room database seeded by `TestDatabaseModule` (see `di/TestDatabaseModule.kt`).

---

## Shared Patterns

### Pattern A: License Header (all new .kt files)

**Source:** Every .kt file in `app/src/main/java/org/connectbot/` starts with this block.
**Apply to:** `AltScreenParser.kt`, `AltScreenParserTest.kt`, `WheelDirection.kt`, `RelayAltScreenWiringTest.kt`, `TerminalBridgeSendMouseWheelTest.kt`.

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
```

**Apply to:** All new .kt files. Spotless will flag missing headers.

### Pattern B: StateFlow + `_backingField` + `asStateFlow()` Exposure

**Source:** `TerminalBridge.kt:166-178` (two examples in the same block — `_fontSizeFlow` + `_mouseReportingState`).
**Apply to:** `_alternateScreenActive` in TerminalBridge.

```kotlin
private val _mouseReportingState =
    MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)

val mouseReportingState: StateFlow<MouseReportingState> =
    _mouseReportingState.asStateFlow()
```

Pair with an `internal fun updateXxx(value)` setter at the bottom of the file (see pattern at `TerminalBridge.kt:1082-1084`).

### Pattern C: Observability Timber.d in bridge send methods

**Source:** `TerminalBridge.kt:543` (`Timber.d("sendMouseClick row=%d col=%d state=%s", ...)`)
**Apply to:** `sendMouseWheel` in TerminalBridge.

- Log BEFORE gate checks (so gate failures still appear in logcat for diagnosis).
- Stable field order for smoke-matrix grep: `dir=<enum> row=<int> col=<int> state=<class.simpleName> altScreen=<bool>`.
- Use `%s` / `%d` format specifiers, not string templates — matches Timber's internal placeholder-based implementation.
- Field names (`dir=`, `row=`, `col=`, `state=`, `altScreen=`) — treat as a stable log contract the manual smoke matrix greps against.

### Pattern D: Transport send via `transportOperations.trySend(TransportOperation.WriteData(bytes))`

**Source:** `TerminalBridge.kt:79` (channel decl), `TerminalBridge.kt:527-529` (`injectString`), `TerminalBridge.kt:545-547` (`sendMouseClick`).
**Apply to:** `sendMouseWheel`.

```kotlin
transportOperations.trySend(
    TransportOperation.WriteData(bytes)
)
```

- NEVER call `transport.write(...)` directly from the Compose thread or UI layer.
- The operation consumer at `TerminalBridge.kt:301` (`for (operation in transportOperations)`) drains on a dedicated coroutine.
- `TransportOperation` is a private sealed class — use only the public bridge methods that wrap `trySend`.

### Pattern E: `internal` visibility for Relay→Bridge setters

**Source:** `TerminalBridge.kt:1075-1084` (`updateMouseReportingState`).
**Apply to:** `updateAlternateScreenActive` in TerminalBridge.

- `internal` keeps the setter package-private (Kotlin module-level) so Relay (same package) can write, but UI cannot.
- KDoc must explicitly state: "UI code should only read ..., never write to it."

### Pattern F: Pure-JVM service classes with plain-JUnit + AssertJ tests

**Source:** `MouseSequenceParser.kt` + `MouseSequenceParserTest.kt`, `MouseEventEncoder.kt` + `MouseEventEncoderTest.kt`, `TerminalCellMetrics.kt`.
**Apply to:** `AltScreenParser.kt` + `AltScreenParserTest.kt`.

- No `@RunWith(AndroidJUnit4::class)` — plain JUnit 4.
- No Robolectric — no Android imports.
- Tests live in `app/src/test/` (NOT `app/src/androidTest/`).
- `import org.assertj.core.api.Assertions.assertThat`
- `import org.junit.Test`
- Test method names with backtick-quoted spaces.
- Pure `ByteArray` / `MutableList` fixtures — no mocks for the parser itself.

### Pattern G: Additive Modifier Chaining on Outer Compose Box

**Source:** `ConsoleScreen.kt:516-565` (existing tap `.pointerInput(...)` on outer Box).
**Apply to:** Phase 4 scroll `.pointerInput(...)` on the SAME Box.

- Chain the new modifier BEFORE or AFTER the existing one — Compose pointer-input routes every event to every modifier regardless of order.
- Key list includes ALL state flags that affect the gesture's correctness: `(bridge, mouseReportingState, alternateScreenActive, fontSize)`.
- Early-return at the outer lambda when gates fail (NOT inside `awaitEachGesture`) — skips both setup and the gesture loop.

### Pattern H: Cell-Metric Computation Per Gesture (not cached)

**Source:** `ConsoleScreen.kt:544-556` (tap loop computes metrics INSIDE the gesture, after `awaitFirstDown`).
**Apply to:** Phase 4 scroll loop — compute metrics at start of each gesture or at lambda entry.

- Font-size reactivity is required (Phase 3 D-06 lock).
- `computeCellMetrics(fontResult.typeface, fontSize, density)` is cheap — no need to cache across frames.
- Combined with the `pointerInput` key `fontSize` argument, lambda restarts on font-size change AND metrics recompute on each gesture — two layers of correctness.

---

## No Analog Found

All Phase 4 files have a direct or near-direct analog. No fallback to RESEARCH.md "state of the art" patterns is needed.

| File | Reason |
|------|--------|
| (none) | (all files map to an existing analog or are self-extensions) |

---

## Metadata

**Analog search scope:**
- `app/src/main/java/org/connectbot/service/` (all .kt files — particularly `MouseSequenceParser.kt`, `MouseEventEncoder.kt`, `TerminalBridge.kt`, `Relay.kt`, `TerminalCellMetrics.kt`, `MouseReportingState.kt`)
- `app/src/test/java/org/connectbot/service/` (unit test style — `MouseSequenceParserTest.kt`, `MouseEventEncoderTest.kt`)
- `app/src/test/manual/` (manual smoke matrix — `phase-03-mouse-click-smoke.md`)
- `app/src/main/java/org/connectbot/ui/screens/console/` (Compose gesture mount point — `ConsoleScreen.kt`)
- `app/src/androidTest/java/org/connectbot/` (Compose UI tests, if planner creates one — `HostListScreenTest.kt` as reference)

**Files scanned:** 10 read fully (MouseSequenceParser, MouseSequenceParserTest, MouseEventEncoder, MouseEventEncoderTest, MouseReportingState, TerminalCellMetrics, phase-03-mouse-click-smoke.md, HostListScreenTest) + 3 targeted reads (TerminalBridge, Relay, ConsoleScreen).

**Phase manifest dependencies (carry forward into each plan's -SUMMARY.md):**
- `requires: 02-01-PLAN` — `MouseReportingState` StateFlow + `MouseEncodingFormat` enum (consumed in `sendMouseWheel` gate).
- `requires: 02-02-PLAN` — Relay DECSET parser wiring (duplicated additively for 1049/1047/47).
- `requires: 03-01-PLAN` — `MouseEventEncoder` (extended with WHEEL_UP/WHEEL_DOWN) + `TerminalCellMetrics` (reused for cellHeightPx and pixelToCell).
- `requires: 03-02-PLAN` — `TerminalBridge.sendMouseClick` pattern (mirrored in `sendMouseWheel`) + outer Box + pointerInput in ConsoleScreen (sibling scroll pointerInput added here).

**Pattern extraction date:** 2026-04-21
