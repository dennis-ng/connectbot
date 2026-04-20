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

class AltScreenParserTest {

    private val events = mutableListOf<Boolean>()
    private val parser = AltScreenParser { events.add(it) }

    private fun feed(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        parser.parse(bytes, 0, bytes.size)
    }

    @Test
    fun `DECSET 1049 transitions alternateScreenActive to true`() {
        feed("\u001B[?1049h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `DECSET 1047 transitions alternateScreenActive to true`() {
        feed("\u001B[?1047h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `DECSET 47 transitions alternateScreenActive to true`() {
        feed("\u001B[?47h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `DECRESET 1049 after DECSET 1049 emits false`() {
        feed("\u001B[?1049h")
        feed("\u001B[?1049l")
        assertThat(events).containsExactly(true, false)
    }

    @Test
    fun `OR-fold enter 1049 enter 1047 exit 1049 stays true`() {
        feed("\u001B[?1049h")
        feed("\u001B[?1047h")
        feed("\u001B[?1049l")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `OR-fold enter 1049 and 1047 then exit both emits false after last clears`() {
        feed("\u001B[?1049h")
        feed("\u001B[?1047h")
        feed("\u001B[?1049l")
        feed("\u001B[?1047l")
        assertThat(events).containsExactly(true, false)
    }

    @Test
    fun `combined DECSET 1049 and 1047 in one sequence emits single true`() {
        feed("\u001B[?1049;1047h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `sequence split across two parse calls still resolves`() {
        feed("\u001B[?1")
        assertThat(events).isEmpty()
        feed("049h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `ESC split from rest of sequence still resolves`() {
        feed("\u001B")
        feed("[?1049h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `plain text does not trigger any state change`() {
        feed("hello world\n")
        assertThat(events).isEmpty()
    }

    @Test
    fun `non-private CSI ending in h does not trigger`() {
        feed("\u001B[4h")
        assertThat(events).isEmpty()
    }

    @Test
    fun `unrelated private mode 25 cursor visibility is ignored`() {
        feed("\u001B[?25h")
        assertThat(events).isEmpty()
    }

    @Test
    fun `unrelated private mode 2004 bracketed paste is ignored`() {
        feed("\u001B[?2004h")
        assertThat(events).isEmpty()
    }

    @Test
    fun `redundant DECSET 1049 does not re-emit`() {
        feed("\u001B[?1049h")
        feed("\u001B[?1049h")
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `DECRESET when already disabled does not emit`() {
        feed("\u001B[?1049l")
        assertThat(events).isEmpty()
    }

    @Test
    fun `parser respects offset and length bounds`() {
        val prefix = "garbage".toByteArray(Charsets.ISO_8859_1)
        val seq = "\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        val suffix = "trailer".toByteArray(Charsets.ISO_8859_1)
        val combined = prefix + seq + suffix
        parser.parse(combined, prefix.size, seq.size)
        assertThat(events).containsExactly(true)
    }

    @Test
    fun `parser does not mutate input buffer`() {
        val input = "\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        val snapshot = input.copyOf()
        parser.parse(input, 0, input.size)
        assertThat(input).isEqualTo(snapshot)
    }

    @Test
    fun `mixed DECSET 1049 with cursor-visibility param emits only true`() {
        feed("\u001B[?1049;25h")
        assertThat(events).containsExactly(true)
    }
}
