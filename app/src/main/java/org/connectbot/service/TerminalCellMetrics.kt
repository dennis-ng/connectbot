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

import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

/**
 * Rendered cell dimensions in pixels. `cellWidthPx` = `measureText("M")`;
 * `cellHeightPx` = `descent - ascent`. Matches termlib's internal formula —
 * DO NOT use `TerminalBridge.setFontSize`'s bookkeeping values, which compute
 * width from a different character and height including leading. See
 * RESEARCH.md Pitfall 3.
 */
data class CellMetrics(val cellWidthPx: Float, val cellHeightPx: Float)

/**
 * Map a local pointer offset (in pixels, relative to the terminal Box) to a
 * 1-based `(row, col)` cell coordinate, clamped to the grid bounds. Row is
 * returned first, col second — pair with named destructuring
 * `val (row, col) = pixelToCell(...)` at the call site.
 *
 * Does NOT inset the offset for the termlib frame stroke — termlib applies
 * its outline via `Modifier.border(...)` which draws INSIDE bounds without
 * padding the content. See RESEARCH.md Pitfall 2.
 */
fun pixelToCell(
    offsetX: Float,
    offsetY: Float,
    metrics: CellMetrics,
    rows: Int,
    cols: Int
): Pair<Int, Int> {
    val col = (offsetX / metrics.cellWidthPx).toInt() + 1
    val row = (offsetY / metrics.cellHeightPx).toInt() + 1
    return row.coerceIn(1, rows) to col.coerceIn(1, cols)
}

/**
 * Pure-JVM computation — no Android runtime needed. Callers supply the font
 * measurement functions; used by the Android-facing overload below and
 * directly by unit tests.
 */
internal fun computeCellMetrics(
    measureM: () -> Float,
    ascent: () -> Float,
    descent: () -> Float
): CellMetrics = CellMetrics(
    cellWidthPx = measureM(),
    cellHeightPx = descent() - ascent()
)

/**
 * Compute cell metrics from a [Typeface] + font size. Mirrors termlib's
 * internal `TextPaint.measureText("M")` + `(descent - ascent)` formula so tap
 * hit-targets align with rendered glyphs.
 */
fun computeCellMetrics(
    typeface: Typeface,
    fontSizeSp: Float,
    density: Density
): CellMetrics {
    val paint = TextPaint().apply {
        this.typeface = typeface
        textSize = with(density) { fontSizeSp.sp.toPx() }
    }
    val fm = paint.fontMetrics
    return computeCellMetrics(
        measureM = { paint.measureText("M") },
        ascent = { fm.ascent },
        descent = { fm.descent }
    )
}
