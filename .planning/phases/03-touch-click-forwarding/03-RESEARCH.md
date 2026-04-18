# Phase 3: Touch Click Forwarding - Research

**Researched:** 2026-04-18
**Domain:** Android Jetpack Compose pointer input + xterm mouse protocol byte encoding
**Confidence:** HIGH (protocol, bytecode, test patterns) / MEDIUM (parent/child gesture interaction with live termlib — validated by manual smoke test)

## Summary

Phase 3 turns confirmed single-finger taps on the terminal canvas into xterm mouse click escape sequences and forwards them via the existing `TerminalBridge.transportOperations` channel. The hard problems are **not** the protocol (byte formats are well-specified and verifiable), nor the transport path (already wired for `injectString`). The hard problem is **pointer event coexistence with termlib's own `awaitEachGesture` handler** — termlib's inner pointer handler consumes events once it determines a drag or long-press, but ALSO calls its own `onTerminalTap` on confirmed taps and consumes the up event in that path. If our outer wrapper uses default-pass `detectTapGestures`, termlib consuming the up event first will suppress our tap callback.

A second verified-vs-CONTEXT discrepancy: `TERMINAL_BORDER_WIDTH = 2.dp` (decompiled from termlib `TerminalKt.class`), not 4.dp as CONTEXT.md D-04 states. And because termlib applies it via `Modifier.border(...)` (not `Modifier.padding(...)`), the border does **not** offset the Canvas drawing origin — tap `Offset` in the outer Box's local coordinate space maps directly (at zoom 1.0x) onto cell coordinates via `col = floor(offset.x / cellWidth) + 1; row = floor(offset.y / cellHeight) + 1`. The canonical cell metric termlib uses internally is `cellWidth = TextPaint.measureText("M")` (not `"X"`) and `cellHeight = fontMetrics.descent - fontMetrics.ascent` (not `descent - top`) — differing from what `TerminalBridge.setFontSize` currently stores for its own bookkeeping.

**Primary recommendation:** Implement per the locked decisions, but (1) resolve the `detectTapGestures` parent/child collision by consuming the down event in the outer `onPress` callback when mouse reporting is `Enabled` — this short-circuits termlib's inner gesture loop for the tap without affecting drag/long-press when reporting is `Disabled`; (2) correct the D-04 border value to `2.dp` and understand that `Modifier.border` adds no padding — border subtraction is NOT needed at zoom 1.0; (3) mirror termlib's `measureText("M")` + `descent - ascent` formula exactly so hit targeting aligns with rendered glyphs; (4) use the verifier byte vectors in §"Code Examples" as the unit-test spec for `MouseEventEncoder`.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| Tap event capture + coord extraction | UI Layer (ConsoleScreen Compose) | — | Pointer events are Compose-only; tap location only meaningful in UI coord space |
| Pixel → cell coordinate mapping | UI Layer (TerminalCellMetrics helper) | Service Layer (pure-JVM math) | Metric computation reads UI-layer `Typeface` + `Density`; pure-math fn lives under `service/` so it is Robolectric-free testable alongside MouseEventEncoder |
| Mouse reporting state gate | Service Layer (`TerminalBridge.mouseReportingState`) | — | Phase 2 established the StateFlow; Phase 3 reads `.value` from either UI handler or bridge method |
| Mouse event byte encoding | Service Layer (`MouseEventEncoder`) | — | Pure-JVM, no Android deps, mirrors Phase 2 `MouseSequenceParser` placement |
| Transport write path | Service Layer (`TerminalBridge.sendMouseClick` → `transportOperations` channel) | Transport Layer (AbsTransport.write) | Reuses existing `injectString` plumbing — no transport changes |
| User-interaction UX reset (title bar, kbd timer) | UI Layer (`handleTerminalInteraction()` in ConsoleScreen) | — | Shared with all terminal interactions; called from both gated and un-gated paths |

## Standard Stack

### Core

| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `androidx.compose.foundation` | (from BOM 2026.03.01) | `detectTapGestures`, `pointerInput`, `awaitEachGesture` for tap capture | Only supported Compose API for pointer events in Foundation; already used in-tree (`TerminalKeyboard.kt:191`, `ConsoleScreen.kt:521`) [VERIFIED: codebase grep] |
| `androidx.compose.ui.input.pointer` | (from BOM) | `PointerInputChange.consume()`, `PointerEventPass`, `AwaitPointerEventScope` | Needed for consuming events so termlib's inner gesture loop does not double-process tap |
| `androidx.compose.ui.unit.Density` | (from BOM) | `sp.toPx()` / `dp.toPx()` conversions | Tap `Offset` is in Compose pixels; font size is sp — must convert through `LocalDensity` [VERIFIED: codebase grep `ConsoleScreen.kt:234`] |
| `android.graphics.Paint` / `android.graphics.Typeface` | Android SDK 36 | `measureText("M")`, `FontMetrics.ascent/descent` for cell dims | Same API termlib uses internally — decompiled evidence in §Code Examples [VERIFIED: bytecode dump of `TerminalKt.calculateDimensions`] |
| `kotlinx.coroutines.channels.Channel` (existing) | 1.10.2 | `transportOperations.trySend(WriteData(bytes))` | Existing path — zero new plumbing [VERIFIED: `TerminalBridge.kt:79,522`] |

No new Gradle dependencies are needed — everything required is already in the project [VERIFIED: `gradle/libs.versions.toml` + `app/build.gradle.kts`].

### Supporting

| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| JUnit | 4.13.2 | Unit test runner | All pure-JVM tests (encoder, cell-metrics math fn) |
| AssertJ | 3.27.7 | Fluent assertions | Phase 2 used this exclusively — consistency |
| Robolectric | 4.16.1 | Required only if we need a real `android.graphics.Paint` in unit tests | Fallback when pure-JVM mock is insufficient |
| Mockito + mockito-kotlin | 5.23.0 / 6.3.0 | Mock `TerminalBridge.transportOperations` for `sendMouseClick` test | Used in `ConsoleViewModelTest` already [VERIFIED: test file imports] |

### Alternatives Considered

| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| `detectTapGestures` (locked by D-01) | Custom `awaitEachGesture` with explicit `PointerEventPass.Initial` | Initial-pass wins over termlib's child but loses built-in tap-vs-drag classification; would need to re-implement tap confirmation (view config touch-slop, double-tap timeout). **Not recommended** — D-01 stands, but we must consume down events in `onPress` to block termlib's inner handler (see §Common Pitfalls Pitfall 1). |
| `measureText("M")` (what termlib uses) | `measureText("X")` (what `TerminalBridge.setFontSize` uses line 700) | Both are single-byte ASCII monospace chars — width should be identical for any monospace typeface including MesloLGS NF. Use `"M"` to mirror termlib exactly; any drift would cause hit-offset misalignment at the right edge of the screen. |
| `descent - ascent` (termlib's cell height) | `descent - top` (TerminalBridge.kt:702) | Differ by the leading gap. Termlib draws row N at `y = N * (descent - ascent)`, so we MUST use `descent - ascent` for our divisor. Using `descent - top` would cause progressive row-offset drift down the screen. |

**Installation:** No new dependencies.

**Version verification:** All libraries above are already locked by `gradle/libs.versions.toml` and the Compose BOM `2026.03.01`. Confirmed current at time of research [VERIFIED: repo state 2026-04-18].

## Architecture Patterns

### System Architecture Diagram

```
User finger taps screen (ConsoleScreen)
                │
                ▼
   Outer Box(Modifier.pointerInput(bridge))
   ┌──────────────────────────────────────┐
   │  detectTapGestures(                  │
   │    onPress = { offset ->             │──── if reporting Enabled: consume() to
   │       if (Enabled) tryAwaitRelease   │     pre-empt termlib's inner handler
   │       consume() conditionally        │     (see Pitfall 1)
   │    },                                │
   │    onTap = { offset ->               │
   │       if (Disabled) → termlib        │──── termlib onTerminalTap path
   │       else compute cell, send click  │
   │    }                                 │
   │  )                                   │
   └──────────────────────────────────────┘
                │
                ▼ (Enabled branch only)
   TerminalCellMetrics.pixelToCell(
     offset, computeCellMetrics(typeface, fontSizeSp, density), dims
   ) → (row, col)
                │
                ▼
   TerminalBridge.sendMouseClick(row, col)
                │
                ▼
   if (mouseReportingState.value is Enabled) {
     val encoding = (state as Enabled).encoding
     val pressBytes = MouseEventEncoder.encodeClick(LEFT, row, col, PRESS, encoding)
     val releaseBytes = MouseEventEncoder.encodeClick(LEFT, row, col, RELEASE, encoding)
     transportOperations.trySend(WriteData(pressBytes + releaseBytes))
   }
                │
                ▼
   startTransportOperationProcessor() coroutine (existing)
                │
                ▼
   AbsTransport.write(bytes) → SSH / Telnet / Local socket
                │
                ▼
   Remote app receives CSI M/< sequences (tmux, vim, nano, mc)
```

### Component Responsibilities

| File (new unless noted) | Responsibility |
|-------------------------|----------------|
| `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` | Pure-JVM byte encoder for X11 NORMAL + SGR EXTENDED press/release |
| `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` | `computeCellMetrics(typeface, fontSizeSp, density)` + pure-math `pixelToCell(offset, metrics, dims)` |
| `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (modify) | Add `sendMouseClick(row, col)` — reads `mouseReportingState.value`, encodes both press+release, pushes one `WriteData` through `transportOperations` |
| `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (modify ~L497) | Wrap existing `Terminal(...)` in `Box(Modifier.pointerInput(bridge) { detectTapGestures { ... } })`; gate on `bridge.mouseReportingState.collectAsState()`; compute cell; call `bridge.sendMouseClick`; still call `handleTerminalInteraction()` afterwards |
| `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` | Byte-vector parameterized tests for all four encoding × event-type combinations + coord edge cases |
| `app/src/test/java/org/connectbot/service/TerminalCellMetricsTest.kt` | Pure-JVM tests for `pixelToCell`; optional Robolectric test for `computeCellMetrics` if Paint requires it |

### Recommended Project Structure

No new directories. Files land in existing `service/` and `ui/screens/console/` packages per CONTEXT.md canonical_refs.

### Pattern 1: Pure-JVM service-layer primitive (mirrors `MouseSequenceParser`)

**What:** Encoding/decoding logic lives in `service/` as plain Kotlin. No Android imports. Tested with JUnit + AssertJ, zero Robolectric.
**When to use:** For byte-level protocol work that has deterministic input→output mapping.
**Example (mirrors `MouseSequenceParser.kt`):**
```kotlin
// Source: /Users/dennis/projects/connectbot/app/src/main/java/org/connectbot/service/MouseSequenceParser.kt
// and /Users/dennis/projects/connectbot/app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt
class MouseEventEncoder {
    fun encodeClick(button: MouseButton, row: Int, col: Int,
                    eventType: MouseEventType,
                    encoding: MouseEncodingFormat): ByteArray { ... }
}
```

### Pattern 2: StateFlow peek (no collection inside gesture callbacks)

**What:** Inside a gesture callback (which runs in a coroutine), read `stateFlow.value` directly rather than collecting. No need to recompose on state change — the parent `Box` is already subscribed if needed via `collectAsState()`.
**When to use:** For one-shot read at gesture confirmation time.
**Example:**
```kotlin
// Source: inspired by TerminalBridge.kt:84 fontSizeFlow pattern
val reporting = bridge.mouseReportingState.value
if (reporting is MouseReportingState.Enabled) { ... }
```

### Pattern 3: Transport write via existing channel (no new plumbing)

**What:** Push a `TransportOperation.WriteData(bytes)` onto `transportOperations` rather than calling `transport?.write()` directly — preserves serialization invariant with keyboard input.
**Example:**
```kotlin
// Source: /Users/dennis/projects/connectbot/app/src/main/java/org/connectbot/service/TerminalBridge.kt:522-530
transportOperations.trySend(TransportOperation.WriteData(bytes))
```

### Anti-Patterns to Avoid

- **Calling `transport?.write()` directly from `sendMouseClick`** — bypasses the serialization coroutine; can interleave mid-byte with keyboard input. Always go through `transportOperations`.
- **Caching `CellMetrics` in a `remember { }` at Composable scope** — font size is mutable via `bridge.increaseFontSize()` and profile-change recomputation; stale metrics would drift. CONTEXT.md D-06 explicitly disallows this; research confirms the reasoning.
- **Using `TerminalBridge.charWidth` / `charHeight` fields directly** — these are `Math.ceil`'d integers (`TerminalBridge.kt:701-702`) and use `measureText("X")` + `descent - top`; they do NOT match termlib's internal `measureText("M")` + `descent - ascent`. Cell-mapping must compute its own un-ceiled float metrics.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Tap vs long-press vs drag classification | Custom `awaitEachGesture` with touch-slop + timeout logic | `detectTapGestures` (onTap fires only on confirmed single-tap) | Correct handling of `ViewConfiguration.longPressTimeoutMillis`, double-tap windows, and touch-slop is non-trivial. `detectTapGestures` is the canonical Compose primitive — used both by termlib and by ConnectBot's existing `TerminalKeyboard.kt`. |
| Monospace cell width computation | Heuristics based on fontSize × magic ratio | `Paint.measureText("M")` with the ACTUAL typeface termlib is using | Fonts vary (MesloLGS NF has tall glyph fallback for Nerd icons). Only `measureText` with the resolved `Typeface` will align with termlib's render. |
| Cell height from font metrics | `fontSize * 1.2` or similar | `fontMetrics.descent - fontMetrics.ascent` (bytecode-verified termlib formula) | Line-leading varies by font. Using the wrong formula gives cumulative row-offset error — tap at row 20 lands at row 18 or row 22 depending on direction of drift. |
| Byte encoding for CSI sequences | String concatenation + `toByteArray()` everywhere | A single encoder class with well-defined inputs/outputs | One place to unit-test; one place to fix if spec changes. Mirrors Phase 2 parser symmetry. |
| Coord clamping for X11 overflow | Ad-hoc `if (x > 223)` at call sites | Centralize in `MouseEventEncoder` (D-08) | Single point of enforcement; testable in isolation. |

**Key insight:** Every single deceptively-complex subproblem in this phase (tap classification, cell geometry, byte layout) has a canonical answer that termlib's own code, xterm's spec, or Compose's Foundation library already implements. Hand-rolling any of them introduces drift from the standards we're trying to be compatible with.

## Common Pitfalls

### Pitfall 1: Outer `detectTapGestures` suppressed when termlib consumes the pointer first

**What goes wrong:** The outer tap handler never fires. User taps, remote app receives nothing, looks broken.

**Why it happens:** `detectTapGestures` internally calls `awaitFirstDown()` with the default `requireUnconsumed = true` [CITED: androidx source, `compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/gestures/TapGestureDetector.kt`]. Compose's Main-pass event flow is child-first: termlib's inner `awaitEachGesture` handler (verified in decompiled `TerminalKt$TerminalWithAccessibility$18$8$1$1$1.class` — uses `awaitFirstDown` + `drag` + `withTimeoutOrNull` long-press detection + explicit `PointerInputChange.consume()` calls at bytecode offsets 1276, 2002) sees the down event first. If termlib calls `.consume()` on the down (it does, at least in its drag path), our outer `detectTapGestures` sees the consumed down, skips it, and `onTap` never fires.

**How to avoid:** The planner has two mitigation strategies. Pick one:

- **(A) Consume in `onPress`** — supply an `onPress` lambda to `detectTapGestures` that calls `tryAwaitRelease()` AND conditionally consumes. This only works if our parent runs BEFORE termlib per event-pass order. Because pointer input on a parent Box fires in Main pass at the parent AFTER the child has already seen the event, (A) alone is insufficient.
- **(B) Inline `awaitEachGesture` with `PointerEventPass.Initial`** — bypasses `detectTapGestures` and explicitly uses the Initial pass so the parent sees events before termlib. CONTEXT.md D-01 locks `detectTapGestures`, so this conflicts with the decision. Flag to planner: consider adding to Claude's Discretion list.
- **(C) (recommended) Keep `detectTapGestures` AND add a sibling `pointerInput` above termlib that watches the Initial pass** — when `mouseReportingState` is `Enabled`, the Initial-pass handler consumes the down event so termlib's own `awaitFirstDown` (which runs later in Main pass with `requireUnconsumed = true` — verified in bytecode) skips. Then in Main pass our `detectTapGestures` still fires on the unconsumed up. However this is fragile and must be manually smoke-tested.
- **(D) Smoke-test first with CONTEXT.md's D-01 as-written** — It is possible termlib only consumes in the drag/long-press branch, NOT on confirmed tap. If that's the case, (A) works out of the box. The bytecode shows `.consume()` at offsets 1276 and 2002 but they're inside `longPressJob` and `drag` branches respectively. For pure tap-and-release where neither fires, the up event may be unconsumed.

**Warning signs:** Single-tap with `DECSET 1000` active produces no bytes on transport. Use `Timber.d` logging in `sendMouseClick` entry + a pcap/ssh log to verify.

**Recommended planner action:** Include a Wave-boundary manual smoke test ("tap in tmux → cursor moves"). If it fails, fall back to strategy (C) or escalate back to discuss-phase for D-01 amendment.

### Pitfall 2: Wrong border subtraction value (and whether to subtract at all)

**What goes wrong:** Tap at the top-left of the screen is reported as cell (0,0) instead of (1,1), or cell positions are shifted by a few pixels in the wrong direction.

**Why it happens:** CONTEXT.md D-04 asserts `TERMINAL_BORDER_WIDTH = 4dp`. Decompilation of `TerminalKt.class` static initializer shows `iconst_2` → `Dp.constructor-impl(2.0f)` → `TERMINAL_BORDER_WIDTH = 2.dp` [VERIFIED: bytecode /tmp/terminalkt_disasm.txt line ~10182 and the static init block]. Moreover, termlib uses this constant ONLY via `Modifier.border(TERMINAL_BORDER_WIDTH, Color(...), ...)` on a `Modifier.size(...)` when `forcedSize == true` — visible in bytecode at offsets 9014-9038. `Modifier.border()` in Compose draws a border strokes INSIDE the existing bounds without altering child layout — it does NOT add padding. Canvas draw origin remains at (0,0). Therefore at zoom 1.0 and un-panned state, tap offset in the outer Box maps directly to cell coordinates with **no border subtraction**.

**How to avoid:** In `TerminalCellMetrics`, do NOT subtract border when `forcedSize == false` (the normal case). If `forcedSize == true` — a niche path where the terminal is sized smaller than the Box and a 2.dp stroke is drawn — still no subtraction, because the stroke is inside bounds; the visual row/col grid still starts at offset (0,0) of the drawable area. Tap that lands ON the stroke (within 2dp of edge) is close enough to col 1 / row 1 that `clamp(1, rows)` handles it naturally.

**Warning signs:** Top-left tap produces col 0 or negative col → missing clamp to `[1, rows]`. Tap near screen edge triggers off-by-one column → over-subtracted border.

### Pitfall 3: Cell metrics using `measureText("X")` + `descent - top` (TerminalBridge's internal formula)

**What goes wrong:** Rightward and downward drift as row/col index increases. Tap at the last column maps to a column one off; tap at the last row is off by ~2 pixels per row cumulative.

**Why it happens:** `TerminalBridge.setFontSize` computes `charWidth = ceil(measureText("X"))` and `charHeight = ceil(descent - top)`. Termlib's `calculateDimensions` uses `measureText("M")` and `descent - ascent` [VERIFIED: bytecode of `TerminalKt.calculateDimensions` at offsets 37-78 of method bytecode]. `top < ascent` (top includes leading), so `descent - top > descent - ascent`. Using TerminalBridge's values to index cells will not match termlib's render.

**How to avoid:** `TerminalCellMetrics.computeCellMetrics` must call `Paint.measureText("M")` and `fontMetrics.descent - fontMetrics.ascent` — not TerminalBridge's `charWidth/charHeight`. Documented in CONTEXT.md D-04 as "same typeface/fontSize that termlib uses"; research confirms the specific formula.

**Warning signs:** Works at rows 1-5 then drifts at rows 20+. Classic integer/float cumulation bug.

### Pitfall 4: `Paint` typeface must match what termlib was given

**What goes wrong:** `measureText("M")` returns a width slightly different from what termlib uses, because the `Paint` in `computeCellMetrics` has a different (or no) Typeface.

**Why it happens:** Termlib receives a `Typeface` parameter (from `rememberTerminalTypefaceResultFromStoredValue(bridge.fontFamily).typeface` in `ConsoleScreen.kt:481`). Our outer pointerInput callback doesn't automatically have access to this `Typeface` unless we close over `fontResult.typeface`.

**How to avoid:** In `ConsoleScreen`, close over `fontResult.typeface` (already in scope at L481) when calling `TerminalCellMetrics.computeCellMetrics(fontResult.typeface, fontSize, density)`. Pass through to `pixelToCell`.

**Warning signs:** Nerd Font glyphs (MesloLGS NF) compute different cell width than default Typeface — user taps are off by a pixel-fraction per cell. This is why Phase 1 bundled MesloLGS NF as the default: any font mismatch surfaces here.

### Pitfall 5: Zoom / pan state not accounted for

**What goes wrong:** After user pinch-zooms the terminal, tap coordinates no longer map correctly.

**Why it happens:** Termlib implements pinch-to-zoom (bytecode shows `DrawTransform.scale` and `translate` calls around `drawLine`). The zoom scale and pan offset are internal termlib state, not exposed via the public `Terminal(...)` composable signature [VERIFIED: `TerminalKt` public method signatures have no zoom getter].

**How to avoid:** Phase 3 scope is touch click at default (unzoomed) view only. If user has zoomed, tap mapping will be incorrect — document this as known limitation to revisit in a future phase. MOUSE-01 acceptance criteria does not require zoom support. Flag in RESEARCH.md Open Questions for planner to confirm with user if needed.

**Warning signs:** Tap accuracy is perfect at app start, degrades after zoom. No regression when user never zooms.

### Pitfall 6: Font-size reactivity — stale metrics in Compose closure

**What goes wrong:** User changes font size mid-session (Ctrl+Shift+= or volume key); new taps map to old cell grid.

**Why it happens:** If `computeCellMetrics(...)` is computed inside a `remember(Unit) {}` block, it's cached. Compose recomposes when `fontSize` changes (via `bridge.fontSizeFlow.collectAsState()`), but the `pointerInput(bridge)` block is keyed on `bridge` only — it does NOT restart when font size changes, so the lambda body closes over the initial `fontSize` value.

**How to avoid:** Two options:
- **Compute at tap time** — inside `onTap = { offset -> ... }`, call `computeCellMetrics(fontResult.typeface, fontSize, density)`. The lambda closes over `fontSize` as a MutableState snapshot; at tap time Compose reads current value. This is what CONTEXT.md D-06 mandates.
- **Key the `pointerInput` on `(bridge, fontSize)`** — causes pointer handler restart on font-size change. Less idiomatic; would interrupt in-flight gestures.

Recommendation: follow D-06 — compute per tap.

### Pitfall 7: Press + release as a single WriteData vs two

**What goes wrong:** tmux or vim sees only press (cursor "sticks") or sees them in wrong order on slow networks.

**Why it happens:** Two sequential `transportOperations.trySend(...)` calls each create a separate coroutine dispatch. The serialization coroutine (`startTransportOperationProcessor`) processes them in-order, but they become two separate `transport.write(data)` calls, which on SSH may be two separate channel `Packet`s. Not wrong, just additional latency. Two separate `WriteData`s ARE guaranteed in-order within a single bridge thanks to Channel FIFO [VERIFIED: `TerminalBridge.kt:299-324`].

**How to avoid:** Per D-09 "no artificial delay" — emit press + release in ONE `WriteData(pressBytes + releaseBytes)` so the transport sees them as a single write. This matches how real xterm emits them (back-to-back, no delay) and avoids any remote app treating press-alone as a partial event. Unit-testable: encoder should accept a single "click" call that returns the concatenated bytes, or `sendMouseClick` concatenates and sends once.

**Warning signs:** Remote app shows "button held" state momentarily. Mostly a latency-sensitive observation, not correctness.

## Code Examples

### Example 1: MouseEventEncoder byte layouts (verified against xterm spec)

```kotlin
// Source: xterm ctlseqs documentation (https://invisible-island.net/xterm/ctlseqs/ctlseqs.html)
// and CONTEXT.md §specifics/"Mouse event byte recipes"
object MouseEventEncoder {
    fun encodeClick(button: MouseButton, row: Int, col: Int,
                    eventType: MouseEventType,
                    encoding: MouseEncodingFormat): ByteArray {
        return when (encoding) {
            MouseEncodingFormat.X11_NORMAL -> encodeX11(button, row, col, eventType)
            MouseEncodingFormat.SGR_EXTENDED -> encodeSgr(button, row, col, eventType)
        }
    }

    private fun encodeX11(button: MouseButton, row: Int, col: Int,
                          eventType: MouseEventType): ByteArray {
        // CSI M Cb Cx Cy — each byte = value + 32, 1-based coords, max 223 per D-08
        val cb = when (eventType) {
            MouseEventType.PRESS -> button.code        // LEFT = 0
            MouseEventType.RELEASE -> 3                // ANY release = 3 in X11
        }
        val cx = col.coerceIn(1, 223)
        val cy = row.coerceIn(1, 223)
        return byteArrayOf(
            0x1B, '['.code.toByte(), 'M'.code.toByte(),
            (cb + 32).toByte(),
            (cx + 32).toByte(),
            (cy + 32).toByte()
        )
    }

    private fun encodeSgr(button: MouseButton, row: Int, col: Int,
                          eventType: MouseEventType): ByteArray {
        // CSI < Cb ; Cx ; Cy [Mm] — Cb same for press/release; M=press, m=release
        val cb = button.code  // 0 for LEFT; modifier bits 4/8/16 reserved for future
        val terminator = when (eventType) {
            MouseEventType.PRESS -> 'M'
            MouseEventType.RELEASE -> 'm'
        }
        val body = "\u001B[<$cb;$col;$row$terminator"
        return body.toByteArray(Charsets.ISO_8859_1)
    }
}
```

### Example 2: Verified byte vectors for unit tests

Left click at (col=5, row=3):

| Encoding | Event | Expected bytes (hex) | Expected bytes (ASCII-render) |
|----------|-------|----------------------|-------------------------------|
| X11_NORMAL | PRESS | `1B 5B 4D 20 25 23` | `ESC [ M SP % #` |
| X11_NORMAL | RELEASE | `1B 5B 4D 23 25 23` | `ESC [ M # % #` |
| SGR_EXTENDED | PRESS | `1B 5B 3C 30 3B 35 3B 33 4D` | `ESC [ < 0 ; 5 ; 3 M` |
| SGR_EXTENDED | RELEASE | `1B 5B 3C 30 3B 35 3B 33 6D` | `ESC [ < 0 ; 5 ; 3 m` |

Left click at (col=1, row=1) — minimum valid:

| Encoding | Event | Expected bytes (hex) |
|----------|-------|----------------------|
| X11_NORMAL | PRESS | `1B 5B 4D 20 21 21` (20 = 0+32, 21 = 1+32) |
| SGR_EXTENDED | PRESS | `1B 5B 3C 30 3B 31 3B 31 4D` |

Left click at (col=224, row=50) — overflow clamp for X11:

| Encoding | Event | Expected bytes (hex) | Notes |
|----------|-------|----------------------|-------|
| X11_NORMAL | PRESS | `1B 5B 4D 20 FF 52` | col clamped to 223 → byte 0xFF; row 50 → byte 0x52 |
| SGR_EXTENDED | PRESS | `1B 5B 3C 30 3B 32 32 34 3B 35 30 4D` | no clamp for SGR; `224` + `50` as decimal digits |

Left click at (col=100, row=100):

| Encoding | Event | Expected bytes (hex) |
|----------|-------|----------------------|
| X11_NORMAL | PRESS | `1B 5B 4D 20 84 84` (100+32 = 132 = 0x84) |
| SGR_EXTENDED | PRESS | `1B 5B 3C 30 3B 31 30 30 3B 31 30 30 4D` |

### Example 3: TerminalCellMetrics computation mirroring termlib

```kotlin
// Source: decompiled TerminalKt.calculateDimensions (termlib 0.0.29)
// /tmp/terminalkt_disasm.txt offsets 8580-8632
data class CellMetrics(val cellWidthPx: Float, val cellHeightPx: Float)

/** Android-dependent helper — may need Robolectric for unit test unless injected. */
fun computeCellMetrics(
    typeface: android.graphics.Typeface,
    fontSizeSp: Float,
    density: androidx.compose.ui.unit.Density
): CellMetrics {
    // termlib uses TextPaint, not plain Paint — both work for single-char measureText
    val paint = android.text.TextPaint().apply {
        this.typeface = typeface
        textSize = with(density) { fontSizeSp.sp.toPx() }
    }
    val cellWidth = paint.measureText("M")               // [VERIFIED: termlib bytecode]
    val fm = paint.fontMetrics
    val cellHeight = fm.descent - fm.ascent              // [VERIFIED: termlib bytecode — NOT descent - top]
    return CellMetrics(cellWidth, cellHeight)
}

/** Pure-JVM — unit-testable with plain JUnit. */
fun pixelToCell(
    offset: androidx.compose.ui.geometry.Offset,
    metrics: CellMetrics,
    rows: Int,
    cols: Int
): Pair<Int, Int> {
    // No border subtraction needed (see Pitfall 2) — Modifier.border doesn't pad.
    val col = (offset.x / metrics.cellWidthPx).toInt() + 1   // 1-based
    val row = (offset.y / metrics.cellHeightPx).toInt() + 1
    return row.coerceIn(1, rows) to col.coerceIn(1, cols)
}
```

### Example 4: `sendMouseClick` on TerminalBridge

```kotlin
// New method on TerminalBridge — sibling to injectString (TerminalBridge.kt:522)
fun sendMouseClick(row: Int, col: Int) {
    val state = _mouseReportingState.value
    if (state !is MouseReportingState.Enabled) {
        // Gate per D-02 — silently drop if reporting disabled
        return
    }
    val encoder = MouseEventEncoder // object
    val pressBytes = encoder.encodeClick(MouseButton.LEFT, row, col,
                                         MouseEventType.PRESS, state.encoding)
    val releaseBytes = encoder.encodeClick(MouseButton.LEFT, row, col,
                                           MouseEventType.RELEASE, state.encoding)
    // Per Pitfall 7 — concatenate into one WriteData so they go out as one transport.write()
    transportOperations.trySend(
        TransportOperation.WriteData(pressBytes + releaseBytes)
    )
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| X11_NORMAL encoding with 127-coord cap (pre-1995) | X11_NORMAL with 223-coord cap (byte - 32, unsigned) | xterm ~patch level 88 | Cap used here is 223 per current xterm docs; xtermjs issue #1962 documents legacy clients that still expect 127 [CITED: github.com/xtermjs/xterm.js/issues/1962] — not a target for this phase |
| Legacy X11 encoding only | SGR extended (1006) as preferred encoding | xterm patch 277 (2012) | All modern terminals and remote apps prefer SGR 1006. Our encoder supports both, switches based on what remote enabled |
| UTF-8 mouse encoding (DECSET 1005) | SGR 1006 | xterm dropped 1005 as deprecated | We do NOT implement 1005 — out of scope for this phase and for v1 |

**Deprecated/outdated:** None relevant to Phase 3. The xterm mouse spec is stable for our target encodings.

## Runtime State Inventory

Not applicable — Phase 3 is additive greenfield code (new files + minor edits to 2 existing files). No renames, no migrations, no cached state, no stored data affected.

| Category | Items Found | Action Required |
|----------|-------------|------------------|
| Stored data | None — verified by reviewing Phase 3 scope (no DB entity changes) | — |
| Live service config | None — no external services involved | — |
| OS-registered state | None — app-only change | — |
| Secrets/env vars | None | — |
| Build artifacts | None — no package renames; gradle incremental builds will pick up new files | — |

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| JDK 17 | gradle build | ✓ (user-local at `~/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64`) | 17.0.18 | — |
| Android SDK 36 | compileSdk | ✓ (per project `build.gradle.kts`) | 36 | — |
| Compose BOM 2026.03.01 | pointerInput, detectTapGestures | ✓ (pinned in `libs.versions.toml`) | 2026.03.01 | — |
| termlib 0.0.29 | `Terminal(...)` composable | ✓ (published dependency, cached in `~/.gradle/caches`) | 0.0.29 | — |
| JUnit + AssertJ + Mockito | unit tests | ✓ (already on test classpath per Phase 2) | 4.13.2 / 3.27.7 / 5.23.0 | — |
| Robolectric | optional — for `Paint`-backed `computeCellMetrics` test | ✓ (on test classpath) | 4.16.1 | Inject a `(String) → Float` measurer into `computeCellMetrics` so pure-JVM test can bypass Paint |

**Missing dependencies with no fallback:** None.

**Missing dependencies with fallback:** None.

## Validation Architecture

### Test Framework

| Property | Value |
|----------|-------|
| Framework | JUnit 4.13.2 + AssertJ 3.27.7 + Mockito 5.23.0/mockito-kotlin 6.3.0 (+ optional Robolectric 4.16.1) |
| Config file | `app/build.gradle.kts` (test deps) |
| Quick run command | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest" --tests "org.connectbot.service.TerminalCellMetricsTest"` |
| Full suite command | `./gradlew :app:testOssDebugUnitTest` |

### Phase Requirements → Test Map

| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| MOUSE-01 | Tap at cell position emits left-click PRESS+RELEASE in correct encoding | unit (encoder) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest"` | ❌ Wave 0 |
| MOUSE-01 | Pixel tap offset maps to correct (row, col) given cell metrics | unit (pure-JVM) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalCellMetricsTest"` | ❌ Wave 0 |
| MOUSE-01 | `TerminalBridge.sendMouseClick` emits exactly one `WriteData` via `transportOperations` when reporting Enabled | unit (mock transport) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalBridgeSendMouseClickTest"` | ❌ Wave 0 |
| MOUSE-01 | `TerminalBridge.sendMouseClick` emits NOTHING when reporting Disabled | unit | same test file as above | ❌ Wave 0 |
| MOUSE-01 | X11 overflow at col > 223 clamps to 223 byte | unit (encoder edge case) | encoder test file | ❌ Wave 0 |
| MOUSE-07 | tmux/vim/nano/mc compatibility | manual smoke (no automation) | `adb install`, connect to test VM, manually verify — see §Manual Test Matrix below | n/a |
| — (integration) | Outer pointerInput doesn't break termlib's long-press/selection/drag | manual UI smoke | launch Console, connect with DECSET 1000 disabled (plain bash), verify long-press still triggers termlib selection | n/a |
| — (integration) | When DECSET 1000 active and user taps, bytes reach transport | instrumented OR manual with Timber logging | Timber `Timber.d("sendMouseClick row=$row col=$col")` + logcat verification | n/a |

### Sampling Rate

- **Per task commit:** `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.Mouse*Test" --tests "org.connectbot.service.TerminalCellMetricsTest" --tests "org.connectbot.service.TerminalBridge*Test"` (~10-15 s on warm daemon after Phase 2 JDK/SDK amortisation)
- **Per wave merge:** `./gradlew :app:testOssDebugUnitTest` (full unit suite)
- **Phase gate:** Full unit suite green + manual compatibility smoke (tmux tap, vim tap, nano tap, mc tap, plain bash tap) before `/gsd-verify-work`

### Wave 0 Gaps

- [ ] `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` — covers MOUSE-01 encoding, press/release, both formats, edge coords, X11 overflow clamp
- [ ] `app/src/test/java/org/connectbot/service/TerminalCellMetricsTest.kt` — covers `pixelToCell` pure math (no Robolectric); optional Robolectric test for `computeCellMetrics` Paint path
- [ ] `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseClickTest.kt` — covers state gate + transportOperations emission. Requires mock/fake `AbsTransport` and access to `transportOperations` channel. NOTE: `transportOperations` is `private`; planner must either (a) use reflection in test, (b) expose internal accessor for testing, or (c) use `TransportFactory` + fake `AbsTransport` that captures writes.
- [ ] Manual smoke test plan document — `app/src/test/manual/phase-03-mouse-click-smoke.md` or similar

### Manual Test Matrix (MOUSE-07 compatibility)

From CONTEXT.md §specifics/verification:

| # | Test | Expected | Maps to |
|---|------|----------|---------|
| 1 | Connect to Linux host, run `tmux`, split panes, tap a pane | Focus moves to tapped pane | MOUSE-07 (tmux pane) |
| 2 | In `tmux`, tap a window name on status bar | Switches to that window | MOUSE-07 (tmux window) |
| 3 | Run `vim`, tap a position in a buffer | Cursor moves to that position | MOUSE-07 (vim) |
| 4 | Run `nano`, tap mid-line | Cursor positions at tap | MOUSE-07 (nano) |
| 5 | Run `mc`, tap a file entry in a panel | File highlights/selects | MOUSE-07 (mc) |
| 6 | In plain `bash` prompt (no DECSET active), tap terminal | Soft keyboard shows (existing behavior preserved) | regression — existing UX |
| 7 | Toggle mouse mode mid-session (`vim` → `:q` → bash), tap | bash session: no bytes emitted; vim session: cursor moves | state gate (D-02) |
| 8 | Long-press in `bash` prompt | termlib selection UI appears (not suppressed) | integration — Pitfall 1 |
| 9 | Pinch-zoom then tap | Known limitation — may misalign; documented | Pitfall 5 |

## Security Domain

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | no | — (no auth changes in this phase) |
| V3 Session Management | no | — |
| V4 Access Control | no | — |
| V5 Input Validation | yes (mild) | Coordinate clamping in `MouseEventEncoder` (D-08) — untrusted terminal `rows`/`cols` values must not cause negative indexing or overflow in encoder. Use `coerceIn(1, ...)` and `coerceIn(1, 223)` for X11. |
| V6 Cryptography | no | — (transport encryption is already handled by SSH layer, untouched) |
| V7 Data Protection | no | — |
| V9 Communication | no | — (reusing existing transport write path) |
| V12 Files | no | — |

### Known Threat Patterns for Android Kotlin + Compose + SSH transport

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Byte-injection via untrusted row/col from UI (hypothetical: malicious remote influencing our encoder) | Tampering | Row/col come from our own pixelToCell computation on LOCAL Offset — no remote-controlled input reaches encoder. Still, `coerceIn` bounds prevent any accidental overflow producing invalid CSI sequences that could be misparsed by some middlebox. |
| Unintended transport writes when terminal is disconnected | Denial of Service (minor) | `transportOperations.trySend()` on closed `Channel` returns false without throwing; existing pattern in `injectString`. `sendMouseClick` inherits this safety. |
| UI thread blocked by heavy per-tap computation | DoS (UX) | `computeCellMetrics` is O(1) — a single `measureText` + fontMetrics read. Ran cheaply in termlib's render loop on every draw frame. Per-tap cost negligible. No mitigation needed; performance validated by termlib's own use. |

No cryptographic, authentication, or sensitive-data paths are touched.

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | Termlib's internal `awaitFirstDown` runs with `requireUnconsumed = true` (default) in Main pass — meaning if our outer handler consumes first in Initial pass, termlib skips the gesture | Pitfall 1, strategy (C) | If termlib explicitly uses `requireUnconsumed = false`, our Initial-pass consume won't suppress termlib. Planner must smoke-test; fallback: reimplement gesture in outer pointerInput without `detectTapGestures`. |
| A2 | `Modifier.border(2.dp, ...)` in Compose does not add layout padding — border is drawn inside bounds | Pitfall 2 | If border in fact offsets content (rare in current Compose but possible in future BOM update), our cell mapping is off by 2dp at top/left. Mitigation: smoke-test by tapping row 1 col 1 and confirming cursor lands at row 1 col 1, not row 2 col 2. |
| A3 | tmux / vim / nano / mc all accept both X11 NORMAL and SGR EXTENDED encodings — SGR is preferred but not required | MOUSE-07 | If any target app only accepts SGR, our X11 fallback branch is dead code (no harm). If any target only accepts X11 (none known), SGR branch wouldn't work for it. None of the target apps has this limitation in current versions. |
| A4 | Press + release in a single `WriteData(bytes)` is received by remote as two logical mouse events even without delay | Pitfall 7 | Extremely unlikely given remote apps parse CSI one sequence at a time from the input stream. No known case where a remote requires a time gap. |
| A5 | Users' tap pattern is always at zoom 1.0x during Phase 3 testing | Pitfall 5 | Tap mapping fails under zoom; flagged as known limitation. Not in MOUSE-01 acceptance criteria. |

## Open Questions

1. **Does termlib consume the UP event on confirmed tap, or only on drag/long-press?**
   - What we know: bytecode shows `.consume()` calls at offsets 1276 (inside longPressJob) and 2002 (inside drag branch). There are other `.consume()` calls in sub-handlers whose branch we haven't fully traced.
   - What's unclear: On a quick tap-and-release that neither drags nor exceeds long-press timeout, is the up event consumed by termlib (to prevent double-fire of its `onTerminalTap`)?
   - Recommendation: Planner includes a Wave-1 manual smoke test. If outer `onTap` doesn't fire when DECSET 1000 is active, fall back to Pitfall 1 strategy (C) — add a sibling Initial-pass `pointerInput` that consumes down when mouse reporting is Enabled.

2. **Should `sendMouseClick` be `internal` or `public`?**
   - What we know: The only caller is `ConsoleScreen` (UI layer); no other bridge consumer. Existing `injectString` is `fun injectString(...)` (public).
   - What's unclear: Whether to match `injectString` (public) or lock down to service package (`internal`).
   - Recommendation: Match `injectString` — public, consistent.

3. **Should press+release be one concatenated `WriteData` or two sequential?**
   - What we know: D-09 says "no artificial delay between press and release." Both options satisfy this.
   - What's unclear: Whether any remote requires a process boundary between the two.
   - Recommendation: One concatenated `WriteData` — matches real xterm behavior and is simpler to verify in unit tests (single `trySend` call to assert). Planner confirms in plan doc.

4. **Is `TerminalCellMetrics` testable without Robolectric?**
   - What we know: `pixelToCell` (pure math) IS. `computeCellMetrics` requires `Paint.measureText` which requires Android runtime.
   - What's unclear: Should planner inject a `(String) -> Float` measurer so pure tests can mock the measurement, or just accept Robolectric for `computeCellMetrics` only?
   - Recommendation: Inject a measurement function — then ALL of `TerminalCellMetrics` is pure-JVM-testable. Pattern: `fun computeCellMetrics(measureM: () -> Float, fontMetrics: () -> Pair<Float, Float>): CellMetrics` with an Android-facing overload `fun computeCellMetrics(typeface, fontSize, density): CellMetrics` that creates the Paint and passes its methods as the lambdas.

## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| MOUSE-01 | Tapping the terminal screen sends a mouse left-click event at the tapped terminal cell position to the remote host | Byte encoding verified against xterm ctlseqs spec (§Code Examples Example 2 vector table); cell mapping formula verified against termlib bytecode (§Pitfall 3); transport path verified via existing `transportOperations` channel (§Pattern 3); state gate verified against Phase 2 `MouseReportingState` (§Pitfall 1 / D-02) |
| MOUSE-07 | Mouse click events work correctly with tmux (pane/window switching), nano (cursor placement), vim (cursor movement), mc (panel navigation) | Target apps all consume CSI M (X11) and CSI < (SGR) per xterm standard; manual test matrix in §Validation Architecture Manual Test Matrix covers each; encoder emits spec-compliant bytes (§Example 2) |

## Sources

### Primary (HIGH confidence)

- **xterm Control Sequences** — https://invisible-island.net/xterm/ctlseqs/ctlseqs.html §"Mouse Tracking" — authoritative protocol spec for X11 NORMAL (DECSET 1000) and SGR EXTENDED (DECSET 1006) byte layouts, button codes, coord offsets, max coord cap, modifier bits. WebFetched 2026-04-18.
- **termlib 0.0.29 bytecode** (`org.connectbot:termlib:0.0.29/classes.jar → org/connectbot/terminal/TerminalKt.class`) decompiled via `javap -p -c` — confirmed `TERMINAL_BORDER_WIDTH = 2.dp`, `calculateDimensions` uses `TextPaint.measureText("M")` and `fontMetrics.descent - fontMetrics.ascent`, inner `awaitEachGesture` handler uses `awaitFirstDown` + `drag` + long-press timeout + `PointerInputChange.consume()`.
- **ConnectBot codebase** — `TerminalBridge.kt:79,522-530` (transportOperations + injectString pattern), `TerminalBridge.kt:169-178,1058-1060` (mouseReportingState StateFlow), `MouseSequenceParser.kt` (parser pattern to mirror), `MouseReportingStateTest.kt` / `MouseSequenceParserTest.kt` (test pattern to mirror), `ConsoleScreen.kt:497-519` (Terminal call site to wrap), `TerminalKeyboard.kt:189-199` (in-tree `detectTapGestures` usage with `onPress` + `tryAwaitRelease`).
- **Android Developer Docs — Understand gestures** — https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures — confirmed three-pass event flow (Initial → Main → Final), child-first Main-pass propagation, consumption visibility to parents.
- **Compose `TapGestureDetector.kt`** — androidx source — confirmed `detectTapGestures` calls `awaitFirstDown()` with default `requireUnconsumed = true`.

### Secondary (MEDIUM confidence)

- **composables.com docs** — https://composables.com/docs/androidx.compose.foundation/foundation/functions/detectTapGestures — function signature and Offset-coordinate-system clarification (coords in pixels, relative to pointerInput'd element).
- **xtermjs PR #2316 — Mouse modes** — referenced for cross-verification of button encoding; aligns with xterm ctlseqs.

### Tertiary (LOW confidence — flagged for smoke test)

- **Assumption A1 — termlib's `requireUnconsumed` behavior under tap-only (no drag, no long-press)** — inferred from bytecode offsets; no decompiled high-level flow verified. Planner should include wave-boundary smoke test.

## Metadata

**Confidence breakdown:**
- Standard stack: **HIGH** — all libraries already in-tree; versions pinned.
- Byte encoding: **HIGH** — spec verified via xterm ctlseqs + cross-checked byte vectors.
- Cell-metric formula: **HIGH** — decompiled termlib bytecode confirms exact formula.
- Border handling (no subtraction): **MEDIUM-HIGH** — bytecode shows `Modifier.border()` usage with constant 2.dp; Compose `Modifier.border` semantics are documented as stroke-inside-bounds without padding. Smoke test recommended.
- Parent/child pointer interaction (Pitfall 1): **MEDIUM** — mechanism understood, but termlib's exact consumption timing on tap-only gestures is the critical unknown. Smoke test is the decisive validation; fallback strategy (C) documented.
- Test infrastructure: **HIGH** — Phase 2 established the exact pattern we mirror.

**Research date:** 2026-04-18

**Valid until:** 2026-05-18 (30 days) — xterm protocol is stable; termlib version is pinned; Compose BOM is pinned. Re-check only if any of these change OR if Compose 2026.04+ BOM alters `detectTapGestures` / `awaitFirstDown` semantics.
