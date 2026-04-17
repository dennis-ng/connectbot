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

class MouseReportingStateTest {

    @Test
    fun `Disabled is a singleton object`() {
        val a: MouseReportingState = MouseReportingState.Disabled
        val b: MouseReportingState = MouseReportingState.Disabled
        assertThat(a).isSameAs(b)
    }

    @Test
    fun `Enabled wraps X11 encoding`() {
        val state: MouseReportingState =
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        assertThat(state).isInstanceOf(MouseReportingState.Enabled::class.java)
        assertThat((state as MouseReportingState.Enabled).encoding)
            .isEqualTo(MouseEncodingFormat.X11_NORMAL)
    }

    @Test
    fun `Enabled wraps SGR extended encoding`() {
        val state: MouseReportingState =
            MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        assertThat((state as MouseReportingState.Enabled).encoding)
            .isEqualTo(MouseEncodingFormat.SGR_EXTENDED)
    }

    @Test
    fun `Enabled data class equality compares encoding`() {
        val a = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        val b = MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        val c = MouseReportingState.Enabled(MouseEncodingFormat.SGR_EXTENDED)
        assertThat(a).isEqualTo(b)
        assertThat(a).isNotEqualTo(c)
    }

    @Test
    fun `Disabled is not equal to Enabled`() {
        val disabled: MouseReportingState = MouseReportingState.Disabled
        val enabled: MouseReportingState =
            MouseReportingState.Enabled(MouseEncodingFormat.X11_NORMAL)
        assertThat(disabled).isNotEqualTo(enabled)
    }

    @Test
    fun `MouseEncodingFormat enum has exactly two values`() {
        assertThat(MouseEncodingFormat.values()).containsExactly(
            MouseEncodingFormat.X11_NORMAL,
            MouseEncodingFormat.SGR_EXTENDED
        )
    }
}
