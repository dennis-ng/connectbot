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

class MouseSequenceParserTest {

    private val events = mutableListOf<MouseReportingState>()
    private val parser = MouseSequenceParser { events.add(it) }

    private fun feed(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        parser.parse(bytes, 0, bytes.size)
    }

    @Test
    fun `DECSET 1000 transitions to Enabled X11_NORMAL`() {
        feed("\u001B[?1000h")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
    }

    @Test
    fun `DECSET 1002 transitions to Enabled X11_NORMAL`() {
        feed("\u001B[?1002h")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
    }

    @Test
    fun `DECSET 1003 transitions to Enabled X11_NORMAL`() {
        feed("\u001B[?1003h")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
    }

    @Test
    fun `DECSET 1006 transitions to Enabled SGR_EXTENDED`() {
        feed("\u001B[?1006h")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
    }

    @Test
    fun `DECSET 1000 then 1006 upgrades X11 to SGR`() {
        feed("\u001B[?1000h")
        feed("\u001B[?1006h")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL),
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
    }

    @Test
    fun `DECSET combined 1000 and 1006 in one sequence yields SGR`() {
        feed("\u001B[?1000;1006h")
        // Only the SGR state is observable externally; the interim X11 state
        // is collapsed because both mode bits are set before emission.
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        )
    }

    @Test
    fun `DECRESET 1000 disables reporting after DECSET 1000`() {
        feed("\u001B[?1000h")
        feed("\u001B[?1000l")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL),
            MouseReportingState.Disabled
        )
    }

    @Test
    fun `DECRESET 1006 after enabling both downgrades to X11_NORMAL`() {
        feed("\u001B[?1000h")
        feed("\u001B[?1006h")
        feed("\u001B[?1006l")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL),
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED),
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
    }

    @Test
    fun `DECRESET combined 1000 and 1006 disables reporting`() {
        feed("\u001B[?1000;1006h")
        feed("\u001B[?1000;1006l")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED),
            MouseReportingState.Disabled
        )
    }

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
    fun `non-DECSET escape sequence is ignored`() {
        // Erase in Display (ESC[2J) — not a mouse mode
        feed("\u001B[2J")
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
    fun `DECSET interleaved with other output emits only once per transition`() {
        feed("before\u001B[?1000hafter")
        assertThat(events).containsExactly(
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        )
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
    fun `DECRESET when already disabled does not emit`() {
        feed("\u001B[?1000l")
        assertThat(events).isEmpty()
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
}
