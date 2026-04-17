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
 * Encoding format for mouse events selected by the remote application via DECSET.
 */
enum class MouseEncodingFormat {
    /** Legacy X11 encoding (DECSET 1000 / 1002 / 1003 without 1006). */
    X11_NORMAL,

    /** SGR extended encoding (DECSET 1006). */
    SGR_EXTENDED
}

/**
 * Whether the remote application has enabled mouse reporting, and with which
 * encoding. Tracked by parsing DECSET/DECRESET escape sequences in the relay
 * byte stream.
 */
sealed class MouseReportingState {
    /** Remote application has not enabled (or has disabled) mouse reporting. */
    object Disabled : MouseReportingState()

    /** Remote application has enabled mouse reporting with the given encoding. */
    data class Enabled(val encoding: MouseEncodingFormat) : MouseReportingState()
}
