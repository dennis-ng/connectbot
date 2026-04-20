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
 * Stateful parser for DECSET / DECRESET alternate-screen-buffer escape sequences
 * (xterm modes 1049 / 1047 / 47).
 *
 * Feed byte ranges in via [parse]; the parser maintains cross-call state so
 * that a sequence split across two buffers (e.g. `\u001B[?1` then `049h`) still
 * resolves. Whenever the derived alternate-screen-active boolean changes,
 * [onStateChange] is invoked with the new value.
 *
 * Tracks the three modes independently and OR-folds them — any mode on means
 * alternate-screen is active; all three off means main-screen.
 *
 * The parser never modifies the input buffer — bytes pass through to the
 * terminal emulator unchanged.
 */
class AltScreenParser(
    private val onStateChange: (Boolean) -> Unit
) {

    private enum class Phase {
        NORMAL, // waiting for ESC
        AFTER_ESC, // saw ESC (0x1B), waiting for '['
        AFTER_CSI, // saw ESC[, waiting for '?' or first parameter byte
        IN_PRIVATE, // in a private-mode CSI (ESC[?...), collecting params
        IN_PUBLIC // in a non-private CSI (ESC[...) — ignored but tracked
    }

    private var phase: Phase = Phase.NORMAL
    private val paramBuffer: StringBuilder = StringBuilder()

    // Three independent alt-screen mode flags. OR-folded to derive active state.
    private var mode1049: Boolean = false
    private var mode1047: Boolean = false
    private var mode47: Boolean = false

    // Last state emitted to the callback; used to suppress duplicate emissions.
    private var lastEmitted: Boolean = false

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

    private fun handlePrivateFinal(finalChar: Char) {
        val params = parseParams(paramBuffer) ?: return
        when (finalChar) {
            'h' -> applyDecset(params)
            'l' -> applyDecreset(params)
            else -> { /* Not a set/reset — ignore */ }
        }
    }

    private fun applyDecset(params: IntArray) {
        var changed = false
        for (mode in params) {
            when (mode) {
                1049 -> if (!mode1049) {
                    mode1049 = true
                    changed = true
                }

                1047 -> if (!mode1047) {
                    mode1047 = true
                    changed = true
                }

                47 -> if (!mode47) {
                    mode47 = true
                    changed = true
                }
            }
        }
        if (changed) emitCurrentState()
    }

    private fun applyDecreset(params: IntArray) {
        var changed = false
        for (mode in params) {
            when (mode) {
                1049 -> if (mode1049) {
                    mode1049 = false
                    changed = true
                }

                1047 -> if (mode1047) {
                    mode1047 = false
                    changed = true
                }

                47 -> if (mode47) {
                    mode47 = false
                    changed = true
                }
            }
        }
        if (changed) emitCurrentState()
    }

    private fun emitCurrentState() {
        val next: Boolean = mode1049 || mode1047 || mode47
        if (next != lastEmitted) {
            lastEmitted = next
            onStateChange(next)
        }
    }

    /**
     * Parse the accumulated parameter string (digits separated by `;`) into an
     * `IntArray`. Returns null if the string is empty or malformed.
     */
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
}
