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

import kotlinx.coroutines.flow.MutableStateFlow
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import java.io.File

/**
 * Locks in the [Relay] wiring contract for Phase 4 (T-04-01 mitigation).
 *
 * These tests verify the six behavioral guarantees that the additive wiring of
 * [AltScreenParser] into [Relay] must honor. They deliberately do NOT instantiate
 * a full [Relay] because termlib's [org.connectbot.terminal.TerminalEmulator] is
 * a sealed interface that Mockito cannot mock. Instead the tests:
 *
 *   * construct a FAKE bridge (a pair of writable [MutableStateFlow]s)
 *   * construct the parser pair EXACTLY the way [Relay.kt] does —
 *     `MouseSequenceParser { bridge.mouseStateFlow.value = it }` and
 *     `AltScreenParser { bridge.altScreenFlow.value = it }`
 *   * replay the Relay byte-pump call pattern:
 *     `if (bytesRead > 0) { mouseSequenceParser.parse(...); altScreenParser.parse(...) }`
 *     on the SAME (buffer, offset, length) tuple per cycle, byte-for-byte identical
 *     to the one live call site inside [Relay.start].
 *   * additionally assert (by reading Relay.kt source) that the real call site
 *     invokes both parsers on the same (buffer, offset, length) tuple and does
 *     not overwrite the source buffer between calls — this is the anchor test
 *     that catches future regressions if anyone reorders, consumes, or splits
 *     the byte range between the two parsers.
 *
 * This gives the plan's required six-guarantee coverage without the Mockito
 * sealed-interface constraint; see 04-01-PLAN.md Task 2 Step 3.
 */
class RelayAltScreenWiringTest {

    /**
     * Fake bridge exposing the same writable surface Relay needs: the two
     * StateFlows plus callback setters.
     */
    private class FakeBridge {
        val altScreenFlow = MutableStateFlow(false)
        val mouseStateFlow = MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)

        fun updateAlternateScreenActive(active: Boolean) {
            altScreenFlow.value = active
        }

        fun updateMouseReportingState(state: MouseReportingState) {
            mouseStateFlow.value = state
        }
    }

    /**
     * Replica of the exact byte-pump call pattern inside Relay.start():
     *
     * ```
     * if (bytesRead > 0) {
     *     mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)
     *     altScreenParser.parse(sourceBuffer.array(), offset, bytesRead)
     * }
     * ```
     *
     * The [payload] is copied into a fresh 4096-byte [ByteArray] at [offset] so
     * we exercise the same offset-respecting contract. This mirrors Relay's
     * `sourceBuffer.allocate(BUFFER_SIZE)` shape exactly.
     */
    private fun driveRelayCycle(
        bridge: FakeBridge,
        mouseSequenceParser: MouseSequenceParser,
        altScreenParser: AltScreenParser,
        payload: ByteArray,
        offset: Int = 0
    ): ByteArray {
        val sourceBuffer = ByteArray(4096)
        System.arraycopy(payload, 0, sourceBuffer, offset, payload.size)
        val snapshotBefore = sourceBuffer.copyOfRange(offset, offset + payload.size)

        val bytesRead = payload.size
        if (bytesRead > 0) {
            mouseSequenceParser.parse(sourceBuffer, offset, bytesRead)
            altScreenParser.parse(sourceBuffer, offset, bytesRead)
        }

        // Return a slice of the buffer that corresponds to the just-read range so
        // the caller can assert byte-identical pass-through (the parsers must NOT
        // mutate the source buffer between the two calls).
        val snapshotAfter = sourceBuffer.copyOfRange(offset, offset + payload.size)
        assertThat(snapshotAfter)
            .describedAs("neither parser may mutate sourceBuffer contents (T-04-01)")
            .isEqualTo(snapshotBefore)
        return snapshotAfter
    }

    /**
     * Build the parser pair wired to [bridge] EXACTLY the way Relay.kt does.
     */
    private fun parsers(bridge: FakeBridge): Pair<MouseSequenceParser, AltScreenParser> {
        val mouse = MouseSequenceParser { newState ->
            bridge.updateMouseReportingState(newState)
        }
        val alt = AltScreenParser { active ->
            bridge.updateAlternateScreenActive(active)
        }
        return mouse to alt
    }

    @Test
    fun `altScreenParser is invoked on same bytes as mouseSequenceParser for each read cycle`() {
        // Guarantee 1: BOTH parsers run in the same if (bytesRead > 0) block,
        // observing a payload that flips BOTH a mouse DECSET and an alt-screen DECSET.
        val bridge = FakeBridge()
        val (mouse, alt) = parsers(bridge)

        // One payload. Single cycle. Both flows must update.
        val payload = "\u001B[?1006h\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        driveRelayCycle(bridge, mouse, alt, payload)

        assertThat(bridge.mouseStateFlow.value)
            .isEqualTo(MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED))
        assertThat(bridge.altScreenFlow.value).isTrue()
    }

    @Test
    fun `input byte array is not mutated after Relay parse-and-forward cycle`() {
        // Guarantee 2 (T-04-01 core mitigation): the source buffer is byte-identical
        // after BOTH parsers run. driveRelayCycle's internal snapshotBefore/After
        // compare already enforces this invariant; we additionally verify with a
        // payload that would expose any CSI-char-by-char overwrite bug.
        val bridge = FakeBridge()
        val (mouse, alt) = parsers(bridge)

        val payload = "\u001B[?1049hhello".toByteArray(Charsets.ISO_8859_1)
        val snapshot = payload.copyOf()
        val after = driveRelayCycle(bridge, mouse, alt, payload)

        assertThat(after).isEqualTo(snapshot)
    }

    @Test
    fun `both parsers handle split-buffer resumption in identical shape across two cycles`() {
        // Guarantee 3: cross-buffer resumption. Split DECSET 1049 across two Relay
        // cycles — "[?1" then "049h". The alt-screen flag must NOT flip on cycle 1
        // (insufficient bytes) and MUST flip on cycle 2 (completion byte seen).
        val bridge = FakeBridge()
        val (mouse, alt) = parsers(bridge)

        val first = "\u001B[?1".toByteArray(Charsets.ISO_8859_1)
        val second = "049h".toByteArray(Charsets.ISO_8859_1)

        driveRelayCycle(bridge, mouse, alt, first)
        assertThat(bridge.altScreenFlow.value)
            .describedAs("alt-screen flag must NOT flip on incomplete sequence")
            .isFalse()

        driveRelayCycle(bridge, mouse, alt, second)
        assertThat(bridge.altScreenFlow.value)
            .describedAs("alt-screen flag must flip on completion byte")
            .isTrue()
    }

    @Test
    fun `altScreenParser state change flips bridge alternateScreenActive StateFlow value`() {
        // Guarantee 4: the callback wired in Relay ACTUALLY flips the observable
        // StateFlow value (not just invokes a setter). Observers downstream of
        // alternateScreenActive.collect {} will see the change.
        val bridge = FakeBridge()
        val (mouse, alt) = parsers(bridge)

        assertThat(bridge.altScreenFlow.value).isFalse() // baseline

        driveRelayCycle(
            bridge,
            mouse,
            alt,
            "\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        )

        assertThat(bridge.altScreenFlow.value).isTrue()
    }

    @Test
    fun `mouseReportingState and alternateScreenActive update independently when bytes carry both DECSETs`() {
        // Guarantee 5: a single buffer containing BOTH a mouse-mode DECSET (1006) AND
        // an alt-screen DECSET (1049) must flip both flows within the same cycle,
        // independently and without interference. Proves the two parsers do not see
        // each other's state.
        val bridge = FakeBridge()
        val (mouse, alt) = parsers(bridge)

        val payload = "\u001B[?1006h\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        driveRelayCycle(bridge, mouse, alt, payload)

        assertThat(bridge.mouseStateFlow.value)
            .isEqualTo(MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED))
        assertThat(bridge.altScreenFlow.value).isTrue()

        // And in the reverse order — alt-screen first, mouse second — same outcome.
        val bridge2 = FakeBridge()
        val (mouse2, alt2) = parsers(bridge2)
        val reversed = "\u001B[?1049h\u001B[?1006h".toByteArray(Charsets.ISO_8859_1)
        driveRelayCycle(bridge2, mouse2, alt2, reversed)

        assertThat(bridge2.mouseStateFlow.value)
            .isEqualTo(MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED))
        assertThat(bridge2.altScreenFlow.value).isTrue()
    }

    @Test
    fun `new Relay instance starts with fresh parser state with no leak across reconnects`() {
        // Guarantee 6: parsers are instance-scoped. A brand-new parser pair must
        // NOT see any state from a previous parser pair — no static/singleton
        // state allowed.
        //
        // Session 1 (simulates a vim session flipping alt-screen true).
        val firstBridge = FakeBridge()
        val (firstMouse, firstAlt) = parsers(firstBridge)
        driveRelayCycle(
            firstBridge,
            firstMouse,
            firstAlt,
            "\u001B[?1049h".toByteArray(Charsets.ISO_8859_1)
        )
        assertThat(firstBridge.altScreenFlow.value).isTrue()

        // Session 2 (simulates a fresh reconnect; parsers are constructed anew).
        val secondBridge = FakeBridge()
        val (secondMouse, secondAlt) = parsers(secondBridge)
        driveRelayCycle(
            secondBridge,
            secondMouse,
            secondAlt,
            "hello world".toByteArray(Charsets.ISO_8859_1)
        )

        // A benign payload with no DECSET must leave the new bridge's flag at false.
        assertThat(secondBridge.altScreenFlow.value).isFalse()
    }

    /**
     * Structural anchor test: asserts via source inspection that the live
     * [Relay.kt] byte-pump really does call BOTH parsers on the SAME
     * (buffer, offset, length) tuple inside a single `if (bytesRead > 0)` block.
     * If someone reorders, removes, or diverges the two call sites in the
     * future, this test catches it.
     */
    @Test
    fun `Relay source calls both parsers on same byte range inside same bytesRead block`() {
        val relayFile = findRelaySource()
        val src = relayFile.readText()

        // The two parse() calls must both appear, unmodified, with identical arguments.
        val mouseCall = Regex(
            """mouseSequenceParser\.parse\(sourceBuffer\.array\(\),\s*offset,\s*bytesRead\)"""
        )
        val altCall = Regex(
            """altScreenParser\.parse\(sourceBuffer\.array\(\),\s*offset,\s*bytesRead\)"""
        )

        assertThat(mouseCall.containsMatchIn(src))
            .describedAs("mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead) must exist in Relay.kt")
            .isTrue()
        assertThat(altCall.containsMatchIn(src))
            .describedAs("altScreenParser.parse(sourceBuffer.array(), offset, bytesRead) must exist in Relay.kt")
            .isTrue()

        // Both must be inside ONE `if (bytesRead > 0) { ... }` block. Extract that block and assert containment.
        val ifBlock = Regex(
            """if\s*\(bytesRead\s*>\s*0\)\s*\{([\s\S]*?)\}""",
            RegexOption.MULTILINE
        ).find(src)
        assertThat(ifBlock).describedAs("Relay.kt must contain an if (bytesRead > 0) block").isNotNull
        val body = ifBlock!!.groupValues[1]
        assertThat(mouseCall.containsMatchIn(body))
            .describedAs("mouseSequenceParser.parse must live inside the if (bytesRead > 0) block")
            .isTrue()
        assertThat(altCall.containsMatchIn(body))
            .describedAs("altScreenParser.parse must live inside the if (bytesRead > 0) block")
            .isTrue()
    }

    private fun findRelaySource(): File {
        // Tests run with the project root as the working directory when invoked by
        // Gradle's test task, but the exact path varies by module. Walk up from
        // user.dir looking for the well-known Relay.kt path.
        var cwd = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val candidate = File(
                cwd,
                "app/src/main/java/org/connectbot/service/Relay.kt"
            )
            if (candidate.exists()) return candidate
            val parent = cwd.parentFile ?: return@repeat
            cwd = parent
        }
        throw AssertionError(
            "Could not locate Relay.kt relative to ${System.getProperty("user.dir")}"
        )
    }
}
