# Stack Research

**Domain:** Android terminal emulator enhancements (font bundling + mouse event forwarding)
**Researched:** 2026-04-15
**Confidence:** HIGH

## Recommended Stack

### Core Technologies

| Technology | Version | Purpose | Why Recommended |
|------------|---------|---------|-----------------|
| `Typeface.createFromAsset()` | Android API 1+ (stable on minSdk 24) | Load bundled TTF from APK assets | The standard Android API for bundled fonts. Unlike `createFromFile()` (used by `LocalFontProvider`), assets are read-only and packaged inside the APK, so there is no filesystem management. Unlike Google Fonts API (used by `TerminalFontProvider`), asset fonts work offline with zero latency and on the `oss` flavor without Play Services. |
| `AssetManager` | Android SDK | Access `assets/fonts/` directory at runtime | Required by `Typeface.createFromAsset()`. Available from any `Context` via `context.assets`. |
| Compose `pointerInput` modifier | Jetpack Compose (already in project BOM 2026.03.01) | Capture tap and scroll gestures on the terminal surface | The Compose-native way to intercept touch events. Applied to the `Terminal` composable's `modifier` parameter. Replaces the old `View.OnTouchListener` pattern. |
| SGR mouse protocol (DECSET 1006) | xterm standard | Encode mouse events as escape sequences | The modern mouse reporting protocol used by all contemporary terminal apps (tmux, vim, nano, mc). Overcomes the 223-column limit of the legacy X10/X11 protocol. This is what Termux implements. |

### Supporting Libraries

| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| `org.connectbot:termlib` | 0.0.29 (existing) | Terminal emulation, rendering via `Terminal` composable | Already in use. The `Terminal` composable accepts a `modifier` param where touch interception is layered. No modifications needed to termlib. |
| `AbsTransport.write(ByteArray)` | Existing API | Write raw escape sequence bytes to the SSH/Telnet/Local transport | The integration point for mouse events. `TerminalBridge` already queues writes via `TransportOperation.WriteData` through a coroutine channel. Mouse escape bytes go through this same path. |

### Development Tools

| Tool | Purpose | Notes |
|------|---------|-------|
| `printf '\e[?1000h\e[?1006h'` | Enable mouse reporting in a test shell | Run this in a connected terminal to verify mouse events are being received. `cat -v` will show the escape sequences. |
| `tmux` / `mc` (Midnight Commander) | End-to-end testing | These apps enable DECSET 1000+1006 automatically. If taps register as clicks and scroll works, the implementation is correct. |

## Font Bundling Approach

### Asset Font Loading (Recommended)

Place the TTF file at `app/src/main/assets/fonts/MesloLGSNerdFont-Regular.ttf`.

```kotlin
// Load once, cache the Typeface
val typeface = Typeface.createFromAsset(context.assets, "fonts/MesloLGSNerdFont-Regular.ttf")
```

**Why assets, not res/font:**
- The `res/font/` XML resource system (API 26+) is designed for declaring fonts in XML layouts. ConnectBot sets fonts programmatically on a `Paint` object (`defaultPaint.typeface = ...`), so the XML system adds ceremony without benefit.
- Assets give direct `Typeface` creation with a single API call, matching the existing `LocalFontProvider` pattern (`Typeface.createFromFile()`).
- The `TerminalFontProvider` already caches `Typeface` objects in a `ConcurrentHashMap`. The asset font follows the same pattern but loads synchronously (no network, sub-millisecond).

### Integration with Existing Font System

The codebase has three font sources:
1. **Google Fonts** (`TerminalFontProvider`) -- async download, requires Play Services, `google` flavor only
2. **Local files** (`LocalFontProvider`) -- user-imported TTFs from storage, `local:filename` prefix
3. **System default** (`Typeface.MONOSPACE`) -- fallback

The bundled Nerd Font becomes a fourth source: **asset fonts**. Integration plan:

| Component | Change |
|-----------|--------|
| `TerminalFont` enum | Add `MESLO_NERD_FONT("Meslo LG S Nerd Font", "")` entry. Empty `googleFontName` since it is not a Google Font. |
| New: `AssetFontProvider` | Small class wrapping `Typeface.createFromAsset()` with caching. Follows `LocalFontProvider` pattern. |
| `TerminalFontCompose.kt` | Extend `rememberTerminalTypefaceResultFromStoredValue()` to check for asset font prefix (e.g., `asset:MesloLGSNerdFont`) before falling through to Google Fonts / local. |
| `Profile.fontFamily` default | Change from `null` (system monospace) to `"MESLO_NERD_FONT"` for new profiles. Existing profiles keep their current value. |
| `TerminalBridge.defaultPaint` | The existing code sets `Typeface.MONOSPACE` as default. The profile observation flow already updates the typeface; no bridge changes needed if the font loads correctly. |

### Font File Details

| Property | Value |
|----------|-------|
| Font name | Meslo LG S Nerd Font |
| File | `MesloLGSNerdFont-Regular.ttf` |
| Size | ~1.5 MB (single weight) |
| License | Apache License 2.0 (permissive, compatible with ConnectBot) |
| Glyph coverage | ASCII + Powerline + Nerd Font icons (Devicons, Font Awesome, etc.) |
| Why this variant | "S" = small/narrow line spacing. Matches Powerlevel10k recommendation. User-specified. |

**APK size impact:** ~1.5 MB uncompressed. Gradle's AAPT2 compresses assets in the APK, so actual APK delta is ~800KB-1MB. Acceptable for a terminal app where the font is a core feature.

## Mouse Event Protocol

### How Terminal Mouse Reporting Works

Terminal mouse reporting is opt-in by the remote application. The protocol flow:

1. Remote app (tmux, vim, etc.) sends DECSET escape: `ESC [ ? 1000 h` (enable press/release tracking)
2. Remote app optionally sends: `ESC [ ? 1006 h` (enable SGR extended encoding)
3. Terminal emulator (ConnectBot) intercepts these and sets internal flags
4. On user touch, terminal emulator encodes the event as an escape sequence and writes it to the transport
5. Remote app receives the escape sequence and handles it

**Critical insight:** ConnectBot's termlib handles step 1-2 internally (it parses DECSET sequences). But ConnectBot needs to:
- Query termlib for whether mouse reporting is active (to decide whether to forward events)
- Generate the escape sequence bytes
- Write them to the transport via `TerminalBridge`

### Escape Sequence Encoding

#### SGR Protocol (DECSET 1006) -- Use This

Format: `ESC [ < Cb ; Cx ; Cy M` (press) or `ESC [ < Cb ; Cx ; Cy m` (release)

Where:
- `Cb` = button code (decimal, no offset)
- `Cx` = column (1-based)
- `Cy` = row (1-based)
- `M` = press, `m` = release

Button codes:
| Code | Meaning |
|------|---------|
| 0 | Left click |
| 1 | Middle click |
| 2 | Right click |
| 64 | Scroll up (wheel) |
| 65 | Scroll down (wheel) |
| 32 | Left button drag (motion with button held) |

Examples:
```
Left click at column 10, row 5:    ESC [ < 0 ; 10 ; 5 M
Left release at column 10, row 5:  ESC [ < 0 ; 10 ; 5 m
Scroll up at column 10, row 5:     ESC [ < 64 ; 10 ; 5 M
Scroll down at column 10, row 5:   ESC [ < 65 ; 10 ; 5 M
```

#### Legacy X11 Protocol (DECSET 1000 without 1006) -- Fallback

Format: `ESC [ M Cb Cx Cy` (3 raw bytes after `M`)

Where:
- `Cb` = 32 + button code
- `Cx` = 32 + column (1-based)
- `Cy` = 32 + row (1-based)

Limitation: coordinates max out at 223 (255 - 32), which limits terminal to 223 columns/rows. SGR has no such limit.

### Implementation in Kotlin

```kotlin
fun encodeMouseEvent(
    button: Int,
    column: Int,  // 1-based
    row: Int,     // 1-based
    pressed: Boolean,
    sgrMode: Boolean
): ByteArray {
    return if (sgrMode) {
        // SGR: ESC [ < button ; column ; row M/m
        val suffix = if (pressed) 'M' else 'm'
        "\u001b[<$button;$column;$row$suffix".toByteArray(Charsets.US_ASCII)
    } else {
        // Legacy X11: ESC [ M (32+button) (32+col) (32+row)
        byteArrayOf(
            0x1b, '['.code.toByte(), 'M'.code.toByte(),
            (32 + button).toByte(),
            (32 + column.coerceAtMost(223)).toByte(),
            (32 + row.coerceAtMost(223)).toByte()
        )
    }
}
```

### Coordinate Translation (Pixel to Terminal Cell)

The `TerminalBridge` already tracks `charWidth` and `charHeight` (pixel dimensions of a single terminal cell). Conversion:

```kotlin
val column = (touchX / bridge.charWidth).toInt() + 1  // 1-based
val row = (touchY / bridge.charHeight).toInt() + 1     // 1-based
```

This mirrors Termux's approach: `column = (int) (event.getX() / mRenderer.mFontWidth)` then `+ 1`.

### Touch Event Capture in Compose

The `Terminal` composable accepts a `modifier` parameter. Wrap it with `pointerInput` to intercept gestures:

```kotlin
Terminal(
    terminalEmulator = bridge.terminalEmulator,
    modifier = Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures { offset ->
                // Convert offset to terminal coordinates and send mouse event
            }
        }
        .pointerInput(Unit) {
            // Scroll detection for mouse wheel
            detectVerticalDragGestures { ... }
        },
    // ... other params
)
```

**Important:** The `pointerInput` must be added BEFORE the Terminal's own touch handling in the modifier chain, or use `awaitPointerEventScope` with `PointerEventPass.Initial` to intercept before the Terminal composable consumes the event.

### How Termux Does It (Reference Implementation)

Termux's approach (from `TerminalView.java` and `TerminalEmulator.java`):

1. **Mode tracking:** `TerminalEmulator` tracks DECSET flags as bitmasks (`DECSET_BIT_MOUSE_TRACKING_PRESS_RELEASE` for 1000, `DECSET_BIT_MOUSE_PROTOCOL_SGR` for 1006)
2. **Active check:** `isMouseTrackingActive()` returns true if 1000 or 1002 is set
3. **Touch routing:** `onTouchEvent()` checks `isMouseTrackingActive()` -- if true, touch goes to `sendMouseEventCode()`; if false, touch goes to scrollback/selection
4. **Coordinate conversion:** `getColumnAndRow()` divides pixel X/Y by font width/height
5. **Scroll handling:** `doScroll()` sends `MOUSE_WHEELUP_BUTTON` (64) or `MOUSE_WHEELDOWN_BUTTON` (65) when mouse tracking is active, otherwise adjusts scrollback `mTopRow`

ConnectBot must replicate this logic but since termlib is external, the mouse tracking state must either be:
- Exposed by termlib's API (check if `TerminalEmulator` has a method like `isMouseTrackingActive()`)
- Or always send mouse events and rely on the remote app ignoring them if it hasn't enabled tracking (less clean but functional)

## Alternatives Considered

| Recommended | Alternative | When to Use Alternative |
|-------------|-------------|-------------------------|
| `Typeface.createFromAsset()` for bundled font | `res/font/` XML font resources (API 26+) | When fonts are used in XML layouts with `android:fontFamily`. ConnectBot uses `Paint.typeface` programmatically, so assets are simpler. |
| `Typeface.createFromAsset()` for bundled font | `ResourcesCompat.getFont()` from `res/font/` | Same as above. Also adds a dependency on parsing font XML that isn't needed. |
| Bundled asset font | Google Fonts API for Meslo | When the font is available on Google Fonts. Meslo LG S Nerd Font is NOT on Google Fonts (it's a community patched font), so bundling is the only option. |
| SGR protocol (1006) as primary | UTF-8 extended coordinates (1005) | Never. UTF-8 mode is deprecated and has encoding ambiguities. SGR is universally supported by modern terminals. |
| Compose `pointerInput` | Wrapping Terminal in `AndroidView` with `OnTouchListener` | When Compose gesture APIs can't capture the needed events. `pointerInput` should work since the Terminal composable participates in Compose's input system. |

## What NOT to Use

| Avoid | Why | Use Instead |
|-------|-----|-------------|
| `Typeface.createFromFile()` for the bundled font | Asset files aren't on the filesystem; this would require extracting to internal storage first (unnecessary copy) | `Typeface.createFromAsset()` reads directly from the APK |
| Google Fonts API for Nerd Font | Meslo LG S Nerd Font is not in the Google Fonts catalog; it's a community-patched font from ryanoasis/nerd-fonts | Bundle as an asset |
| DECSET 1003 (all-motion tracking) | Sends escape sequences on every mouse move, not just clicks/scroll. Generates enormous traffic over SSH. Out of scope per PROJECT.md | DECSET 1000 (press/release) + 1002 (button-event/drag) only |
| Modifying termlib | Project constraint: "changes stay in ConnectBot app layer" | Write escape sequence bytes directly to the transport via `TerminalBridge` |

## Stack Patterns by Variant

**If termlib exposes `isMouseTrackingActive()` or DECSET state:**
- Query it before sending mouse events
- Only forward touch events as mouse sequences when the remote app has opted in
- This is the clean approach matching Termux's behavior

**If termlib does NOT expose mouse tracking state:**
- Always send mouse events on tap/scroll
- Remote apps that haven't enabled mouse reporting will ignore the escape sequences (they appear as garbage text in raw mode, but no well-behaved shell interprets them)
- Less clean but functional; the user requested "always-on" behavior anyway

**For the `oss` flavor (no Google Play Services):**
- The bundled asset font works identically -- no Play Services dependency
- Google Fonts are unavailable in `oss` flavor, making the bundled Nerd Font even more valuable as a high-quality default

## Version Compatibility

| Component | Compatible With | Notes |
|-----------|-----------------|-------|
| `Typeface.createFromAsset()` | All Android versions (API 1+) | Stable, no compatibility concerns on minSdk 24 |
| Compose `pointerInput` | Compose BOM 2026.03.01 (already in project) | Stable API since Compose 1.0 |
| SGR mouse protocol | All modern terminal apps (tmux 2.1+, vim 8+, nano 5+, mc 4.8+) | De facto standard since ~2015 |
| Legacy X11 mouse protocol | All terminal apps with mouse support | Fallback for apps that enable 1000 without 1006 |
| Meslo LG S Nerd Font | Powerlevel10k, Starship, Oh My Posh, any Nerd Font consumer | The recommended font for p10k specifically |

## Sources

- [Xterm Control Sequences (invisible-island.net)](https://invisible-island.net/xterm/ctlseqs/ctlseqs.html) -- authoritative reference for DECSET 1000/1002/1003/1006 and mouse escape sequence encoding (HIGH confidence)
- [Termux TerminalEmulator.java](https://github.com/termux/termux-app/blob/master/terminal-emulator/src/main/java/com/termux/terminal/TerminalEmulator.java) -- reference implementation of `sendMouseEvent()` with SGR/legacy protocol selection (HIGH confidence)
- [Termux TerminalView.java](https://github.com/termux/termux-app/blob/master/terminal-view/src/main/java/com/termux/view/TerminalView.java) -- reference implementation of touch-to-mouse-event coordinate conversion (HIGH confidence)
- [Android Typeface.createFromAsset](https://developer.android.com/reference/android/graphics/Typeface#createFromAsset(android.content.res.AssetManager,%20java.lang.String)) -- official Android API for loading fonts from assets (HIGH confidence)
- ConnectBot codebase analysis: `TerminalFontProvider.kt`, `LocalFontProvider.kt`, `TerminalFontCompose.kt`, `TerminalKeyListener.kt`, `TerminalBridge.kt` -- existing patterns for font loading and input handling (HIGH confidence, direct code review)

---
*Stack research for: ConnectBot font bundling and mouse event forwarding*
*Researched: 2026-04-15*
