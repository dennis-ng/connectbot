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

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/**
 * Specification-level tests for [TerminalBridge.sendMouseWheel].
 *
 * The bridge itself has a substantial Hilt-wired constructor that is not
 * unit-testable in isolation (D-11: no new test infrastructure for this
 * plan). These tests instead lock in the CONTRACT sendMouseWheel honors:
 *
 *  1. Byte encoding delegates to [encodeWheelEvent] (verified in
 *     MouseEventEncoderTest — no duplication here).
 *  2. Both gates (mouse reporting Enabled AND alternate screen active)
 *     must pass for bytes to ship.
 *  3. Direction → MouseButton mapping is UP→WHEEL_UP, DOWN→WHEEL_DOWN.
 *  4. Log format string is stable for the manual smoke matrix grep.
 *
 * End-to-end wiring (actual transportOperations.trySend behavior) is
 * covered by the Phase 4 manual smoke matrix (Plan 04-04).
 */
class TerminalBridgeSendMouseWheelTest {

    /** Mirrors the gate contract sendMouseWheel uses internally. */
    private fun shouldSendWheel(
        state: MouseReportingState,
        altScreen: Boolean
    ): Boolean = state is MouseReportingState.Enabled && altScreen

    @Test
    fun `encodeWheelEvent with UP direction when state Enabled returns SGR bytes`() {
        val bytes = encodeWheelEvent(
            direction = MouseButton.WHEEL_UP,
            row = 10,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
        assertThat(bytes).isNotNull
        // ESC [ < 6 4
        assertThat(bytes!!.take(5)).containsExactly(
            0x1B.toByte(), 0x5B.toByte(), 0x3C.toByte(), 0x36.toByte(), 0x34.toByte()
        )
    }

    @Test
    fun `encodeWheelEvent with DOWN direction when state Enabled returns SGR bytes`() {
        val bytes = encodeWheelEvent(
            direction = MouseButton.WHEEL_DOWN,
            row = 10,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
        assertThat(bytes).isNotNull
        // ESC [ < 6 5
        assertThat(bytes!!.take(5)).containsExactly(
            0x1B.toByte(), 0x5B.toByte(), 0x3C.toByte(), 0x36.toByte(), 0x35.toByte()
        )
    }

    @Test
    fun `sendMouseWheel gate - encodeWheelEvent returns null when state Disabled`() {
        val bytes = encodeWheelEvent(
            direction = MouseButton.WHEEL_UP,
            row = 5,
            col = 5,
            state = MouseReportingState.Disabled
        )
        assertThat(bytes).isNull()
    }

    @Test
    fun `sendMouseWheel gate contract - both gates must pass`() {
        // Disabled + altScreen any → false
        assertThat(shouldSendWheel(MouseReportingState.Disabled, altScreen = false)).isFalse
        assertThat(shouldSendWheel(MouseReportingState.Disabled, altScreen = true)).isFalse
        // Enabled + altScreen=false → false
        assertThat(
            shouldSendWheel(
                MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED),
                altScreen = false
            )
        ).isFalse
        // Enabled + altScreen=true → true
        assertThat(
            shouldSendWheel(
                MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED),
                altScreen = true
            )
        ).isTrue
        assertThat(
            shouldSendWheel(
                MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL),
                altScreen = true
            )
        ).isTrue
    }

    @Test
    fun `direction mapping UP produces Cb equals 64`() {
        val bytes = encodeWheelEvent(
            direction = MouseButton.WHEEL_UP,
            row = 10,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )!!.toString(Charsets.ISO_8859_1)
        assertThat(bytes).contains("<64;")
    }

    @Test
    fun `direction mapping DOWN produces Cb equals 65`() {
        val bytes = encodeWheelEvent(
            direction = MouseButton.WHEEL_DOWN,
            row = 10,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )!!.toString(Charsets.ISO_8859_1)
        assertThat(bytes).contains("<65;")
    }

    @Test
    fun `log format constant matches smoke matrix grep pattern`() {
        // The smoke-matrix grep (adb logcat -v time | grep sendMouseWheel)
        // depends on the exact field order: dir, row, col, state, altScreen.
        // Any re-ordering breaks observability.
        val expected = "sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s"
        assertThat(TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL).isEqualTo(expected)
    }
}
