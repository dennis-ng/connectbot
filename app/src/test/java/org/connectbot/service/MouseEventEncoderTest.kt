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

class MouseEventEncoderTest {

    private fun encode(
        row: Int,
        col: Int,
        eventType: MouseEventType,
        encoding: MouseEncodingFormat
    ): ByteArray = MouseEventEncoder.encodeClick(
        MouseButton.LEFT, row, col, eventType, encoding
    )

    @Test
    fun `X11_NORMAL PRESS at col=5 row=3 emits ESC bracket M SP percent hash`() {
        assertThat(encode(3, 5, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x25, 0x23))
    }

    @Test
    fun `X11_NORMAL RELEASE at col=5 row=3 emits ESC bracket M hash percent hash`() {
        assertThat(encode(3, 5, MouseEventType.RELEASE, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x23, 0x25, 0x23))
    }

    @Test
    fun `SGR_EXTENDED PRESS at col=5 row=3 emits ESC bracket lt 0 semi 5 semi 3 M`() {
        assertThat(encode(3, 5, MouseEventType.PRESS, MouseEncodingFormat.SGR_EXTENDED))
            .isEqualTo("\u001B[<0;5;3M".toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun `SGR_EXTENDED RELEASE at col=5 row=3 emits ESC bracket lt 0 semi 5 semi 3 m`() {
        assertThat(encode(3, 5, MouseEventType.RELEASE, MouseEncodingFormat.SGR_EXTENDED))
            .isEqualTo("\u001B[<0;5;3m".toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun `X11_NORMAL PRESS at col=1 row=1 emits ESC bracket M SP bang bang`() {
        assertThat(encode(1, 1, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x21, 0x21))
    }

    @Test
    fun `SGR_EXTENDED PRESS at col=1 row=1 emits ESC bracket lt 0 semi 1 semi 1 M`() {
        assertThat(encode(1, 1, MouseEventType.PRESS, MouseEncodingFormat.SGR_EXTENDED))
            .isEqualTo("\u001B[<0;1;1M".toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun `X11_NORMAL PRESS at col=100 row=100 emits coords 0x84 0x84`() {
        assertThat(encode(100, 100, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x84.toByte(), 0x84.toByte()))
    }

    @Test
    fun `X11_NORMAL PRESS at col=223 row=223 emits max coords 0xFF 0xFF`() {
        assertThat(encode(223, 223, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0xFF.toByte(), 0xFF.toByte()))
    }

    @Test
    fun `X11_NORMAL PRESS clamps col=224 to 223`() {
        assertThat(encode(50, 224, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0xFF.toByte(), 0x52))
    }

    @Test
    fun `X11_NORMAL PRESS clamps row=224 to 223`() {
        assertThat(encode(224, 50, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x52, 0xFF.toByte()))
    }

    @Test
    fun `X11_NORMAL PRESS clamps col=0 to 1`() {
        assertThat(encode(1, 0, MouseEventType.PRESS, MouseEncodingFormat.X11_NORMAL))
            .isEqualTo(byteArrayOf(0x1B, 0x5B, 0x4D, 0x20, 0x21, 0x21))
    }

    @Test
    fun `SGR_EXTENDED PRESS does not clamp col=224 or row=300`() {
        assertThat(encode(300, 224, MouseEventType.PRESS, MouseEncodingFormat.SGR_EXTENDED))
            .isEqualTo("\u001B[<0;224;300M".toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun `encodeClickPair returns null when state is Disabled`() {
        assertThat(encodeClickPair(row = 3, col = 5, state = MouseReportingState.Disabled))
            .isNull()
    }

    @Test
    fun `encodeClickPair concatenates press and release for X11_NORMAL Enabled state`() {
        val result = encodeClickPair(
            row = 3,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
        assertThat(result).isEqualTo(
            byteArrayOf(
                0x1B, 0x5B, 0x4D, 0x20, 0x25, 0x23,
                0x1B, 0x5B, 0x4D, 0x23, 0x25, 0x23
            )
        )
    }

    @Test
    fun `encodeClickPair concatenates press and release for SGR_EXTENDED Enabled state`() {
        val result = encodeClickPair(
            row = 3,
            col = 5,
            state = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
        assertThat(result).isEqualTo(
            "\u001B[<0;5;3M\u001B[<0;5;3m".toByteArray(Charsets.ISO_8859_1)
        )
    }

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
        // 223+32=255=0xFF — T-04-02 mitigation against coord overflow.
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
}
