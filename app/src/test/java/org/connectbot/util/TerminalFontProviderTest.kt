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

import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TerminalFontProviderTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun `bundled font asset file exists`() {
        val assetPath = "fonts/MesloLGS-NF-Regular.ttf"
        val inputStream = context.assets.open(assetPath)
        assertThat(inputStream).isNotNull()
        val bytes = inputStream.readBytes()
        assertThat(bytes.size).isGreaterThan(1_000_000) // > 1MB
        inputStream.close()
    }

    @Test
    fun `loadBundledFontSuspend returns typeface for valid path`() = runTest {
        val provider = TerminalFontProvider(context)
        val typeface = provider.loadBundledFontSuspend("fonts/MesloLGS-NF-Regular.ttf")
        assertThat(typeface).isNotNull()
    }

    @Test
    fun `loadBundledFontSuspend caches result`() = runTest {
        val provider = TerminalFontProvider(context)
        val first = provider.loadBundledFontSuspend("fonts/MesloLGS-NF-Regular.ttf")
        val second = provider.loadBundledFontSuspend("fonts/MesloLGS-NF-Regular.ttf")
        assertThat(first).isSameAs(second)
    }

    @Test
    fun `loadBundledFontSuspend returns MONOSPACE for invalid path`() = runTest {
        val provider = TerminalFontProvider(context)
        val typeface = provider.loadBundledFontSuspend("fonts/nonexistent.ttf")
        assertThat(typeface).isEqualTo(Typeface.MONOSPACE)
    }

    @Test
    fun `loadFontSuspend routes bundled font to asset loading`() = runTest {
        val provider = TerminalFontProvider(context)
        val typeface = provider.loadFontSuspend(TerminalFont.MESLO_LGS_NF)
        assertThat(typeface).isNotNull()
    }

    @Test
    fun `loadFontFromStoredValueSuspend routes MESLO_LGS_NF to asset loading`() = runTest {
        val provider = TerminalFontProvider(context)
        val typeface = provider.loadFontFromStoredValueSuspend("MESLO_LGS_NF")
        assertThat(typeface).isNotNull()
    }
}
