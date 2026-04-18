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

class TerminalCellMetricsTest {

    @Test
    fun `pixelToCell maps origin (0,0) to row 1 col 1`() {
        val metrics = CellMetrics(cellWidthPx = 10f, cellHeightPx = 20f)
        val (row, col) = pixelToCell(0f, 0f, metrics, rows = 24, cols = 80)
        assertThat(row).isEqualTo(1)
        assertThat(col).isEqualTo(1)
    }

    @Test
    fun `pixelToCell rounds down to the containing cell`() {
        val metrics = CellMetrics(10f, 20f)
        val (row, col) = pixelToCell(49f, 39f, metrics, rows = 24, cols = 80)
        // col = floor(49/10) + 1 = 4 + 1 = 5
        // row = floor(39/20) + 1 = 1 + 1 = 2
        assertThat(row).isEqualTo(2)
        assertThat(col).isEqualTo(5)
    }

    @Test
    fun `pixelToCell clamps col beyond cols to cols`() {
        val metrics = CellMetrics(10f, 20f)
        val (row, col) = pixelToCell(10_000f, 0f, metrics, rows = 24, cols = 80)
        assertThat(row).isEqualTo(1)
        assertThat(col).isEqualTo(80)
    }

    @Test
    fun `pixelToCell clamps row beyond rows to rows`() {
        val metrics = CellMetrics(10f, 20f)
        val (row, col) = pixelToCell(0f, 10_000f, metrics, rows = 24, cols = 80)
        assertThat(row).isEqualTo(24)
        assertThat(col).isEqualTo(1)
    }

    @Test
    fun `pixelToCell clamps negative offsets to row 1 col 1`() {
        val metrics = CellMetrics(10f, 20f)
        val (row, col) = pixelToCell(-5f, -5f, metrics, rows = 24, cols = 80)
        assertThat(row).isEqualTo(1)
        assertThat(col).isEqualTo(1)
    }

    @Test
    fun `pixelToCell at exact cell boundary snaps to next cell`() {
        val metrics = CellMetrics(10f, 20f)
        val (row, col) = pixelToCell(10f, 20f, metrics, rows = 24, cols = 80)
        // offset/size = 1, +1 = 2
        assertThat(row).isEqualTo(2)
        assertThat(col).isEqualTo(2)
    }

    @Test
    fun `computeCellMetrics uses measureM for width and descent minus ascent for height`() {
        val metrics = computeCellMetrics(
            measureM = { 12.5f },
            ascent = { -15f },
            descent = { 5f }
        )
        assertThat(metrics.cellWidthPx).isEqualTo(12.5f)
        // descent - ascent = 5 - (-15) = 20
        assertThat(metrics.cellHeightPx).isEqualTo(20f)
    }

    @Test
    fun `computeCellMetrics handles positive ascent correctly`() {
        val metrics = computeCellMetrics(
            measureM = { 8f },
            ascent = { 3f },
            descent = { 13f }
        )
        assertThat(metrics.cellWidthPx).isEqualTo(8f)
        // descent - ascent = 13 - 3 = 10
        assertThat(metrics.cellHeightPx).isEqualTo(10f)
    }
}
