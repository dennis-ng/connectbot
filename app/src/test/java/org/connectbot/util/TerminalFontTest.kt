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

package org.connectbot.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class TerminalFontTest {

    @Test
    fun `fromName returns MESLO_LGS_NF for its name`() {
        assertThat(TerminalFont.fromName("MESLO_LGS_NF")).isEqualTo(TerminalFont.MESLO_LGS_NF)
    }

    @Test
    fun `MESLO_LGS_NF has correct displayName`() {
        assertThat(TerminalFont.MESLO_LGS_NF.displayName).isEqualTo("MesloLGS Nerd Font")
    }

    @Test
    fun `MESLO_LGS_NF has correct assetPath`() {
        assertThat(TerminalFont.MESLO_LGS_NF.assetPath).isEqualTo("fonts/MesloLGS-NF-Regular.ttf")
    }

    @Test
    fun `MESLO_LGS_NF has empty googleFontName`() {
        assertThat(TerminalFont.MESLO_LGS_NF.googleFontName).isEqualTo("")
    }

    @Test
    fun `isBundledFont returns true for MESLO_LGS_NF`() {
        assertThat(TerminalFont.isBundledFont("MESLO_LGS_NF")).isTrue()
    }

    @Test
    fun `isBundledFont returns false for JETBRAINS_MONO`() {
        assertThat(TerminalFont.isBundledFont("JETBRAINS_MONO")).isFalse()
    }

    @Test
    fun `isBundledFont returns false for null`() {
        assertThat(TerminalFont.isBundledFont(null)).isFalse()
    }

    @Test
    fun `getBundledAssetPath returns path for MESLO_LGS_NF`() {
        assertThat(TerminalFont.getBundledAssetPath("MESLO_LGS_NF")).isEqualTo("fonts/MesloLGS-NF-Regular.ttf")
    }

    @Test
    fun `getBundledAssetPath returns null for JETBRAINS_MONO`() {
        assertThat(TerminalFont.getBundledAssetPath("JETBRAINS_MONO")).isNull()
    }

    @Test
    fun `isPresetFont returns true for MESLO_LGS_NF`() {
        assertThat(TerminalFont.isPresetFont("MESLO_LGS_NF")).isTrue()
    }

    @Test
    fun `getDisplayName returns correct name for MESLO_LGS_NF`() {
        assertThat(TerminalFont.getDisplayName("MESLO_LGS_NF")).isEqualTo("MesloLGS Nerd Font")
    }

    @Test
    fun `getGoogleFontName returns empty for MESLO_LGS_NF`() {
        assertThat(TerminalFont.getGoogleFontName("MESLO_LGS_NF")).isEqualTo("")
    }

    @Test
    fun `all existing entries have null assetPath`() {
        val existingEntries = TerminalFont.entries.filter { it != TerminalFont.MESLO_LGS_NF }
        assertThat(existingEntries).allSatisfy { font ->
            assertThat(font.assetPath).isNull()
        }
    }

    @Test
    fun `isBundledFont returns false for blank string`() {
        assertThat(TerminalFont.isBundledFont("")).isFalse()
    }
}
