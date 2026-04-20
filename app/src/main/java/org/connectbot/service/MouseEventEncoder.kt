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
 * Mouse button identifier for click events. Modifier bits (4 = Shift, 8 = Meta,
 * 16 = Ctrl) are reserved for future phases and not used in v1.
 */
enum class MouseButton(val code: Int) {
    /** Primary / left button — Cb = 0 in both X11 NORMAL and SGR EXTENDED. */
    LEFT(0),

    /** Wheel up — Cb = 64 in both X11 NORMAL and SGR EXTENDED (xterm convention). */
    WHEEL_UP(64),

    /** Wheel down — Cb = 65 in both X11 NORMAL and SGR EXTENDED (xterm convention). */
    WHEEL_DOWN(65)
}

/**
 * Mouse event type distinguishing press from release. tmux / vim / nano / mc
 * all require the paired press+release for a click to register.
 */
enum class MouseEventType {
    /** Button pressed down. */
    PRESS,

    /** Button released. */
    RELEASE
}

/**
 * Stateless byte encoder for xterm X11 NORMAL (DECSET 1000/1002/1003) and
 * SGR EXTENDED (DECSET 1006) mouse event sequences.
 *
 * Given a [MouseButton], 1-based (row, col), [MouseEventType], and
 * [MouseEncodingFormat], [encodeClick] returns the exact CSI byte sequence
 * the remote application expects. X11 NORMAL coordinates are clamped to the
 * legacy `[1, 223]` range (byte - 32, max 255 - 32); SGR EXTENDED encodes
 * coordinates as decimal digits with no clamp.
 *
 * Mirrors the Phase 2 [MouseSequenceParser] pattern — pure Kotlin, no Android
 * dependencies, unit-testable with plain JUnit + AssertJ.
 */
object MouseEventEncoder {

    /**
     * Encode a single mouse event (press or release) for the given button at the
     * given 1-based (row, col) cell, using the requested [encoding].
     */
    fun encodeClick(
        button: MouseButton,
        row: Int,
        col: Int,
        eventType: MouseEventType,
        encoding: MouseEncodingFormat
    ): ByteArray {
        return when (encoding) {
            MouseEncodingFormat.X11_NORMAL -> encodeX11(button, row, col, eventType)
            MouseEncodingFormat.SGR_EXTENDED -> encodeSgr(button, row, col, eventType)
        }
    }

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

    private const val ESC: Int = 0x1B
    private const val CSI_OPEN: Int = 0x5B // '['
    private const val SGR_INTRO_LT: Int = 0x3C // '<'
    private val X11_FINAL_M: Byte = 'M'.code.toByte()
    private const val X11_MAX_COORD: Int = 223
    private const val X11_COORD_OFFSET: Int = 32
    private const val X11_RELEASE_BUTTON: Int = 3
}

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

/**
 * Encode a single mouse wheel event at the given 1-based [row]/[col] for the
 * current mouse reporting [state]. Wheel events are press-only (xterm spec —
 * no release counterpart). [direction] must be [MouseButton.WHEEL_UP] or
 * [MouseButton.WHEEL_DOWN]; other buttons throw [IllegalArgumentException].
 *
 * Returns null when reporting is [MouseReportingState.Disabled] so callers can
 * gate without an extra branch — matches the [encodeClickPair] null-gate
 * contract. X11 NORMAL coordinate clamping at 223 (inherited from
 * [MouseEventEncoder.encodeClick]) provides the coord-overflow mitigation for
 * T-04-02.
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
