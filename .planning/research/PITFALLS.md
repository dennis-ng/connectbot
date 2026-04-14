# Domain Pitfalls

**Domain:** Android terminal emulator font bundling and mouse event forwarding
**Researched:** 2026-04-15

## Critical Pitfalls

Mistakes that cause rewrites or major issues.

### Pitfall 1: Nerd Font Variant Selection -- Mono vs Standard vs Propo

**What goes wrong:** Bundling the standard "Nerd Font" or "Nerd Font Propo" variant instead of "Nerd Font Mono" causes icon glyphs to render as double-width characters. The terminal grid assumes every glyph is exactly one cell wide. Double-width Nerd Font icons shift all subsequent characters on the line to the right, breaking prompt alignment, status bars, and any ncurses-based UI.

**Why it happens:** The Nerd Font project ships three variants per family. The standard variant scales icons to up to 2 cells wide; the Propo variant is fully proportional. Only the Mono variant (`--single-width-glyphs` / `--mono` flag) constrains all patched glyphs to single-cell width. Developers grab the first TTF they find without checking the variant.

**Consequences:** Powerlevel10k prompts misalign. Tmux status bars shift. Every line containing a Nerd Font icon has incorrect column positions. Users blame the app, not the font choice.

**Prevention:**
- Bundle specifically `MesloLGS NF` (the Mono variant recommended by Powerlevel10k) -- NOT `MesloLGS Nerd Font` (standard) or `MesloLGS Nerd Font Propo`
- The p10k documentation at `romkatv/powerlevel10k/font.md` specifies exactly which TTF files to use: `MesloLGS NF Regular.ttf`, `MesloLGS NF Bold.ttf`, `MesloLGS NF Italic.ttf`, `MesloLGS NF Bold Italic.ttf`
- Verify by rendering a Powerlevel10k prompt with icons and confirming no column shift occurs

**Detection:** Render a line containing Nerd Font icons followed by regular text. If the regular text after the icon is shifted right by one cell, you have the wrong variant.

**Phase:** Font bundling phase -- validate font variant before any other font work.

---

### Pitfall 2: Cell Width Calculation Mismatch Between Font Metrics and Terminal Grid

**What goes wrong:** The terminal grid calculates cell width from `Paint.getTextWidths("X")` (see `TerminalBridge.setFontSize()`), but Nerd Font glyphs in the Private Use Area (U+E000-U+F8FF, U+F0001-U+FFFFF) may have different advance widths than ASCII characters even in the Mono variant. Android's `Paint` measures the actual font metrics, and some Nerd Font glyphs are slightly wider or narrower than the cell grid expects.

**Why it happens:** The Mono variant constrains glyphs to single-width, but "single-width" in font terms means the advance width equals the font's em-width. Android's text rendering may still produce fractional pixel differences due to hinting, anti-aliasing, and subpixel positioning. The current code uses `Math.ceil(widths[0].toDouble()).toInt()` which rounds up, but glyph rendering may still overflow or underflow the calculated cell boundary.

**Consequences:** Icons appear clipped on the right edge, overlap with adjacent characters, or leave visible gaps. This is especially noticeable at certain font sizes where rounding creates a 1-pixel discrepancy.

**Prevention:**
- After loading the Nerd Font Typeface, measure both ASCII 'X' and a representative Nerd Font glyph (e.g., U+E0A0, the Powerline branch symbol) to confirm their advance widths match
- Use the same `Paint` instance and text size that the terminal renderer uses
- If widths differ, the font variant is wrong or the font has a bug -- fall back to system monospace
- Consider adding a small horizontal padding (1px) to the cell to absorb fractional rounding errors

**Detection:** Render a full line of Nerd Font icons and check for visual clipping or gaps at cell boundaries. Test at multiple font sizes (10sp, 14sp, 18sp, 24sp).

**Phase:** Font bundling phase -- add a font metrics validation step during font loading.

---

### Pitfall 3: Mouse Scroll Gesture Conflicts with Terminal Scrollback

**What goes wrong:** When mouse reporting is enabled (DECSET 1000/1002/1003), scroll gestures that previously scrolled the terminal scrollback buffer are instead captured and forwarded as mouse wheel events (button 64/65) to the remote application. Users lose the ability to scroll back through terminal output. This is the single most common complaint in Android terminal emulators with mouse support.

**Why it happens:** The xterm mouse protocol defines scroll wheel as button events. When an application enables mouse reporting, ALL mouse events including scroll must be forwarded. There is no protocol-level way to distinguish "user wants scrollback" from "user wants to scroll in the application." The Termux project has a dedicated issue (#4302) about this exact problem.

**Consequences:** Users who enable mouse reporting for tmux/vim lose scrollback entirely. This is especially painful on Android where scrollback is the primary way to review command output. Users will disable mouse support or complain loudly.

**Prevention:**
- Implement alternate-screen-aware behavior: when the terminal is in alternate screen mode (used by tmux, vim, nano, mc), forward scroll events as mouse wheel. When in normal screen mode, use scroll for scrollback
- The termlib `TerminalEmulator` should expose whether alternate screen is active -- check for this API
- If termlib does not expose alternate screen state, track DECSET 1049/47 escape sequences to detect it
- As a fallback, consider a two-finger scroll for scrollback vs one-finger scroll for mouse wheel, though this may conflict with pinch-to-zoom

**Detection:** Open tmux, enable mouse mode, then try to scroll back through output history. If scrollback is broken, the gesture routing is wrong.

**Phase:** Mouse event phase -- this is an architecture decision that must be made before implementing scroll forwarding.

---

### Pitfall 4: Mouse Coordinate Off-by-One Errors in SGR vs Normal Mode

**What goes wrong:** The normal xterm mouse protocol (DECSET 1000) uses 1-based coordinates encoded as `raw_value + 32` in a single byte, while SGR extended mode (DECSET 1006) uses 1-based decimal coordinates with no offset. Implementing one encoding and applying it to both modes produces coordinates that are off by 32 or off by 1, causing clicks to land on the wrong cell.

**Why it happens:** Two separate coordinate encoding schemes exist:
- **Normal mode (X10/1000):** `CSI M Cb Cx Cy` where Cx = column + 32, Cy = row + 32, and coordinates are capped at 223 (byte value 255)
- **SGR mode (1006):** `CSI < Cb ; Cx ; Cy M` (press) or `CSI < Cb ; Cx ; Cy m` (release) where Cx and Cy are plain 1-based decimal integers with no upper limit

Developers implement one format, forget the other exists, and the remote application may request either.

**Consequences:** Mouse clicks land on wrong cells. In tmux, clicking a pane border selects the wrong pane. In vim, clicking line 5 positions the cursor on line 4 or 6. In mc (Midnight Commander), clicking a file selects its neighbor.

**Prevention:**
- Track which mouse mode the remote application has enabled by parsing DECSET escape sequences from the output stream: 9 (X10), 1000 (normal), 1002 (button-event), 1003 (any-event), 1006 (SGR extended), 1015 (urxvt)
- The termlib library parses these escape sequences internally -- check if it exposes the current mouse mode. If not, you need to parse DECSET/DECRST sequences in the output stream before they reach termlib, or request this API from termlib
- Implement SGR mode (1006) as the primary target since it is what modern applications request (tmux, vim, etc.) and has no coordinate limits
- Still support normal mode (1000) as fallback for older applications
- **Key detail:** In SGR mode, button release uses lowercase `m`, not `M`. Missing this means applications never see button-up events, breaking drag, selection, and click behavior in tmux

**Detection:** Run `cat -v` in the terminal, tap the screen, and verify the escape sequence matches the expected format for the active mode. Compare coordinates with the actual cell position.

**Phase:** Mouse event phase -- coordinate encoding is the core implementation detail.

---

### Pitfall 5: Writing Mouse Escape Sequences to Wrong Stream

**What goes wrong:** Mouse events are written to the terminal emulator's input (which processes them as if they were output from the remote host) instead of to the transport's output (which sends them to the remote host). Or vice versa: they are written through `terminalEmulator.writeInput()` instead of through `TransportOperation.WriteData`.

**Why it happens:** ConnectBot has two write paths:
1. `terminalEmulator.writeInput()` -- feeds data INTO the terminal emulator (simulates data arriving from remote host)
2. `TransportOperation.WriteData` / `transport.write()` -- sends data TO the remote host

Mouse escape sequences must go to the remote host (path 2), but the naming is confusing. The existing `TerminalKeyListener` correctly uses `transport.write()` for keypresses, but a new developer implementing mouse events might use the wrong path.

**Consequences:** Mouse events are interpreted as terminal output and render as garbage characters on screen, or they silently vanish because the terminal emulator doesn't know what to do with mouse escape sequences in its input stream.

**Prevention:**
- Mouse escape sequences must be sent via `bridge.injectString()` or directly through `transportOperations.trySend(TransportOperation.WriteData(...))` -- the same path used by `TerminalKeyListener` for keyboard input
- Never use `terminalEmulator.writeInput()` for mouse events
- Follow the pattern in `TerminalKeyListener.onKey()` which calls `transport.write()` for keystrokes

**Detection:** Tap the terminal screen. If garbage characters appear, mouse events are going to the wrong stream. If nothing happens at all, check both streams.

**Phase:** Mouse event phase -- first thing to get right before any coordinate logic.

## Moderate Pitfalls

### Pitfall 6: APK Size Bloat from Bundling All Meslo Font Weights

**What goes wrong:** The full Meslo LG Nerd Font package includes Regular, Bold, Italic, Bold Italic across three size variants (S, M, L), totaling 12+ TTF files at ~1.5-2MB each. Bundling all of them adds 20-30MB to the APK.

**Why it happens:** Developers download the full Meslo.zip from the Nerd Fonts release page and bundle everything without considering which files are actually needed.

**Prevention:**
- Bundle only the 4 files recommended by Powerlevel10k for the S (Small) variant: Regular, Bold, Italic, Bold Italic (~6-8MB total)
- Consider bundling only Regular initially (~1.5-2MB) since most terminal rendering uses a single weight
- The existing Google Fonts download system uses the network; bundled fonts add to APK size permanently
- Use Android App Bundle (AAB) format so the font assets are only included for users who install the app (not split by ABI/density, but still better than raw APK)

**Detection:** Check APK size before and after adding font assets. If increase exceeds 3MB for a single variant, review which files are included.

**Phase:** Font bundling phase.

---

### Pitfall 7: Font Not Available on First Render After Install

**What goes wrong:** The bundled font is loaded asynchronously via `TerminalFontProvider`, and the terminal renders with `Typeface.MONOSPACE` before the font load completes. The first session after install shows the wrong font, then switches mid-session when the async load finishes, causing a jarring visual jump and terminal resize (different fonts have different cell dimensions).

**Why it happens:** The existing `TerminalFontProvider` loads fonts via Google Fonts API asynchronously. A bundled font loaded from assets should be synchronous (`Typeface.createFromAsset()`), but if the bundled font is wired through the same async pipeline, the same race condition occurs.

**Prevention:**
- Load bundled asset fonts synchronously via `Typeface.createFromAsset(context.assets, "fonts/MesloLGS_NF_Regular.ttf")` -- this is fast (milliseconds) since the file is local
- Pre-populate the `TerminalFontProvider.fontCache` with the bundled typeface during app initialization
- The existing `TerminalFontProvider` architecture supports caching; inject the bundled font into the cache at startup so subsequent lookups are instant
- Ensure terminal size calculation happens AFTER the correct font is loaded, not before

**Detection:** Force-stop the app, reopen it, connect to a host. If you see a brief flash of a different font or the terminal resizes after connecting, the font load is racing with render.

**Phase:** Font bundling phase -- font loading integration.

---

### Pitfall 8: Pixel-to-Cell Coordinate Mapping Ignores Terminal Padding and Offset

**What goes wrong:** The touch-to-cell calculation divides raw pixel coordinates by cell dimensions without accounting for terminal content offset (padding, toolbar height, status bar insets, Compose layout padding). The resulting column/row is wrong by several cells, especially at the top of the screen.

**Why it happens:** In Compose, the terminal content area may have padding from `Scaffold`, window insets (status bar, navigation bar), the tab row, and the keyboard. The raw touch coordinates from `pointerInput` are relative to the composable that registers the gesture, not necessarily the terminal content origin. Termux's implementation (in `TerminalView.getColumnAndRow()`) accounts for `mRenderer.mFontLineSpacingAndAscent` -- ConnectBot's Compose implementation needs equivalent offsets.

**Consequences:** Taps near the top of the terminal hit the wrong row. Taps near the left edge hit the wrong column. The error is consistent (always off by N cells) rather than random.

**Prevention:**
- Register the `pointerInput` modifier directly on the terminal composable, not on a parent container
- Verify that the offset within the `pointerInput` lambda is relative to the terminal content origin (0,0 = top-left of first terminal cell)
- Account for any font ascent/descent offset used by the terminal renderer
- Test coordinate accuracy by tapping specific cells in a known grid (e.g., `htop` header row, tmux pane borders)

**Detection:** Run `mc` (Midnight Commander) or tmux, tap on a specific UI element. If the wrong element activates, coordinates are offset.

**Phase:** Mouse event phase.

---

### Pitfall 9: Forgetting to Track DECSET/DECRST for Mouse Mode State

**What goes wrong:** The implementation always sends mouse escape sequences regardless of whether the remote application has requested mouse reporting. This causes unexpected behavior in applications that have not opted into mouse mode -- raw escape sequences may appear as garbage text in shells or simple programs.

**Why it happens:** The PROJECT.md says "always-on mouse events (no toggle)" and "remote apps only respond when they've enabled mouse reporting via DECSET." This is partially true -- remote apps that have NOT enabled mouse reporting will see raw escape sequence bytes in their stdin, which they did not ask for. The escape sequences will appear as garbage text in the shell.

**Consequences:** Random `^[[<0;5;10M` strings appear in the bash prompt when the user taps the terminal. Shell history gets polluted with escape sequences. The user experience is terrible for non-mouse-aware applications.

**Prevention:**
- Track the mouse reporting mode by intercepting DECSET/DECRST sequences in the terminal output stream:
  - DECSET 9: X10 mouse reporting
  - DECSET 1000: Normal tracking mode
  - DECSET 1002: Button-event tracking
  - DECSET 1003: Any-event tracking
  - DECSET 1006: SGR extended mode (format modifier, used with 1000/1002/1003)
  - DECRST for the above: disables the respective mode
- Only send mouse escape sequences when a tracking mode (9/1000/1002/1003) is active
- The termlib `TerminalEmulator` likely parses these internally -- check if it exposes a mouse mode query API. If it does, use that. If not, you need to add state tracking
- "Always-on" in the PROJECT.md should mean "always listening for touches and ready to send" not "always sending regardless of remote state"

**Detection:** Open a plain bash shell (no tmux/vim). Tap the screen. If escape sequences appear in the terminal, the mouse mode tracking is missing.

**Phase:** Mouse event phase -- must be implemented before any mouse event sending.

## Minor Pitfalls

### Pitfall 10: Normal Mouse Mode Coordinate Limit at Column/Row 223

**What goes wrong:** In normal (non-SGR) mouse mode, coordinates are encoded as a single byte: `value + 32`. Since a byte maxes at 255, the maximum coordinate is 223. Terminals wider than 223 columns or taller than 223 rows cannot report accurate click positions in normal mode.

**Prevention:**
- This is mainly relevant for large tablets or DeX mode where terminal width can exceed 223 columns
- When coordinates exceed 223, either clamp to 223 (inaccurate but safe) or refuse to send the event
- SGR mode (1006) has no such limit -- prefer it when the application has enabled it
- Most modern applications (tmux, vim) enable SGR mode, so this is an edge case

**Phase:** Mouse event phase -- handle during coordinate encoding.

---

### Pitfall 11: Missing Button Release Events

**What goes wrong:** Android touch events fire `ACTION_DOWN` and `ACTION_UP`, but the implementation only sends mouse press (`M` in SGR, button code in normal) without sending the corresponding release event. Applications like tmux rely on release events to complete click actions.

**Prevention:**
- In SGR mode: send `CSI < Cb ; Cx ; Cy M` on touch down and `CSI < Cb ; Cx ; Cy m` on touch up (note lowercase `m` for release)
- In normal mode: send button code 3 (release) on touch up: `CSI M (3+32) Cx Cy`
- Map `MotionEvent.ACTION_DOWN` / Compose `press` to mouse press, and `ACTION_UP` / `release` to mouse release
- For scroll events, there is no release -- wheel up (button 64) and wheel down (button 65) are single-fire events

**Phase:** Mouse event phase.

---

### Pitfall 12: Nerd Font Breaks Existing Custom Font Selection

**What goes wrong:** The existing font system supports Google Fonts downloads, custom fonts (`custom:` prefix), and local fonts (`local:` prefix). Adding a bundled asset font may conflict with this system if not integrated through the existing `TerminalFont` enum and `TerminalFontProvider` cache.

**Prevention:**
- Add `MESLO_NERD_FONT` to the `TerminalFont` enum with an empty `googleFontName` (since it is bundled, not downloaded)
- Override the loading path in `TerminalFontProvider` to detect this enum value and load from assets instead of Google Fonts
- Ensure the font picker UI shows the bundled font alongside downloadable fonts
- Set the default for new connections/profiles to use the bundled Nerd Font

**Phase:** Font bundling phase -- integrate with existing font system, don't create a parallel path.

---

### Pitfall 13: Compose Gesture Detector Ordering

**What goes wrong:** In Jetpack Compose, multiple `pointerInput` modifiers on the same composable or nested composables compete for gesture ownership. If the terminal's tap detector and the parent's scroll detector both try to claim the pointer, one silently loses. This can cause taps to not register or scroll to break.

**Prevention:**
- Use a single `pointerInput` modifier on the terminal composable that handles both taps and scrolls
- Use `detectTapGestures` for clicks and `detectDragGestures` or `awaitPointerEvent` for scroll-like interactions
- Be aware that Compose gesture detection is cooperative -- the first detector to claim the gesture wins
- Test with the terminal keyboard visible (changes layout) and with the tab bar visible (adds nested scrollable)

**Phase:** Mouse event phase -- gesture architecture.

## Phase-Specific Warnings

| Phase Topic | Likely Pitfall | Mitigation |
|-------------|---------------|------------|
| Font bundling | Wrong Nerd Font variant (Pitfall 1) | Verify MesloLGS NF (Mono) specifically, not MesloLGS Nerd Font |
| Font bundling | APK bloat (Pitfall 6) | Bundle only Regular weight initially (~1.5-2MB), add Bold/Italic later |
| Font bundling | Async load race (Pitfall 7) | Load bundled font synchronously from assets, pre-populate cache |
| Font bundling | Font picker integration (Pitfall 12) | Extend existing TerminalFont enum, don't create parallel system |
| Font bundling | Cell width mismatch (Pitfall 2) | Validate glyph advance width matches ASCII cell width |
| Mouse events | Sending without checking mode (Pitfall 9) | Track DECSET state, only send when app has requested mouse reporting |
| Mouse events | Wrong write stream (Pitfall 5) | Use transport.write() path, never terminalEmulator.writeInput() |
| Mouse events | Coordinate encoding (Pitfall 4) | Implement SGR (1006) and normal (1000) separately with correct encoding |
| Mouse events | Scroll vs scrollback conflict (Pitfall 3) | Alternate-screen-aware gesture routing |
| Mouse events | Pixel-to-cell offset (Pitfall 8) | Register pointerInput on terminal composable, account for all layout offsets |
| Mouse events | Missing release events (Pitfall 11) | Send both press (M) and release (m) in SGR; button 3 release in normal |
| Mouse events | Compose gesture conflicts (Pitfall 13) | Single pointerInput modifier, careful gesture ownership |
| Mouse events | Coordinate limit (Pitfall 10) | Clamp at 223 for normal mode; prefer SGR for large terminals |

## Sources

- [Nerd Fonts FAQ and Troubleshooting](https://github.com/ryanoasis/nerd-fonts/wiki/FAQ-and-Troubleshooting) -- glyph width issues, variant selection
- [Nerd Fonts Terminal Emulator Usage](https://deepwiki.com/ryanoasis/nerd-fonts/4.3-using-with-terminal-emulators) -- Mono vs Standard variants
- [Termux issue #4302: Mouse tracking vs scrollback](https://github.com/termux/termux-app/issues/4302) -- scroll conflict in Android terminal
- [Termux issue #2602: NerdFont double-width characters](https://github.com/termux/termux-app/issues/2602) -- glyph width in Android terminal
- [Termux TerminalView.java](https://github.com/termux/termux-app/blob/master/terminal-view/src/main/java/com/termux/view/TerminalView.java) -- reference implementation for touch-to-mouse mapping
- [Microsoft Terminal issue #296: Incorrect mouse up escape sequence](https://github.com/microsoft/Terminal/issues/296) -- SGR release event encoding bug
- [xterm Control Sequences](https://invisible-island.net/xterm/ctlseqs/ctlseqs.html) -- authoritative mouse protocol specification
- [Powerlevel10k font.md](https://github.com/romkatv/powerlevel10k/blob/master/font.md) -- recommended Meslo font files
- [Nerd Fonts issue #1198: Mono glyphs too wide](https://github.com/ryanoasis/nerd-fonts/issues/1198) -- width issues even in Mono variant
- [Android Font Resources](https://developer.android.com/guide/topics/resources/font-resource) -- bundling fonts in Android apps
- [xterm.js issue #1007: Touch scrolling as arrow keys](https://github.com/xtermjs/xterm.js/issues/1007) -- touch scroll translation
- [SGR 1006 Mouse Tracking format](https://karatos.com/art?id=57f3b9ce-90f2-413f-b1ad-eb729eeb4e63) -- SGR encoding details
