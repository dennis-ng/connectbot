# Architecture Patterns

**Domain:** Font bundling and mouse event forwarding for Android terminal emulator (ConnectBot)
**Researched:** 2026-04-15

## Recommended Architecture

Two independent feature tracks that share no components and can be built in parallel or either-first order.

### Feature 1: Nerd Font Bundling

```
Asset File (TTF in app/src/main/assets/fonts/)
  |
  v
LocalFontProvider.loadFont() or Typeface.createFromAsset()
  |
  v
TerminalFont enum (new MESLO_NERD_FONT entry with "bundled:" prefix)
  |
  v
Profile.fontFamily stored value (default for new profiles)
  |
  v
rememberTerminalTypefaceResultFromStoredValue() [Compose]
  |
  v
Terminal() composable (typeface parameter)
```

### Feature 2: Mouse Event Forwarding

```
Terminal() composable [termlib - touch events]
  |
  v  (onTerminalTap callback or new callback from termlib)
  |
MouseEventHandler (new class in service/)
  - Receives: pixel coordinates, event type (tap/scroll)
  - Needs: charWidth, charHeight from TerminalBridge
  - Produces: ANSI mouse escape sequence bytes
  |
  v
TerminalBridge.transportOperations channel
  - TransportOperation.WriteData(mouseEscapeBytes)
  |
  v
AbsTransport.write(bytes)  [to remote host]
```

### Component Boundaries

| Component | Responsibility | Communicates With |
|-----------|---------------|-------------------|
| `assets/fonts/` | Store bundled TTF files | Android asset system |
| `TerminalFont` enum | Registry of available fonts including bundled | `TerminalFontCompose`, `Profile` |
| `LocalFontProvider` / new `BundledFontProvider` | Load Typeface from assets | `TerminalFontCompose` composables |
| `Profile` entity | Persist font choice per connection profile | Room DB, `TerminalBridge` |
| `TerminalBridge` | Expose `charWidth`, `charHeight`; relay mouse bytes via `transportOperations` channel | `MouseEventHandler`, `AbsTransport` |
| `MouseEventHandler` (new) | Translate pixel coords to terminal row/col; encode ANSI mouse escape sequences | `TerminalBridge`, `Terminal` composable |
| `Terminal` composable (termlib) | Surface touch events; render with custom Typeface | `ConsoleScreen`, `TerminalBridge` |

## Data Flow: Font Bundling

### Asset Placement

Place Meslo LG S Nerd Font TTF files at:
```
app/src/main/assets/fonts/MesloLGSNerdFont-Regular.ttf
app/src/main/assets/fonts/MesloLGSNerdFont-Bold.ttf
app/src/main/assets/fonts/MesloLGSNerdFont-Italic.ttf
app/src/main/assets/fonts/MesloLGSNerdFont-BoldItalic.ttf
```

No `assets/` directory exists today -- it must be created.

### Font Loading Path

The existing font system has three font source types:
1. **Preset** -- `TerminalFont` enum entries loaded via Google Fonts API (`TerminalFontProvider`)
2. **Custom** -- Arbitrary Google Fonts name stored as `custom:FontName` (`TerminalFontProvider`)
3. **Local** -- User-imported TTF files stored as `local:filename.ttf` (`LocalFontProvider`)

**Recommendation: Add a fourth type -- "bundled".**

Introduce a `bundled:` prefix convention (parallel to `local:` and `custom:`). A new `BundledFontProvider` class (or extend `LocalFontProvider`) loads from `assets/fonts/` instead of `filesDir/fonts/`. This avoids modifying the Google Fonts download path and keeps the font source distinction clean.

Alternatively, the simpler approach: add `MESLO_NERD_FONT` as a new `TerminalFont` enum entry but override its loading to use `Typeface.createFromAsset()` instead of Google Fonts. This requires a small change in `TerminalFontProvider` to check for bundled fonts before making a network request.

**Preferred approach: New enum entry + asset loading shortcut in `TerminalFontProvider`.** Rationale: fewer new abstractions, the font is first-class in the picker, and the `TerminalFont` enum already serves as the canonical font registry.

### Storage Value Flow

```
TerminalFont.MESLO_NERD_FONT.name  ("MESLO_NERD_FONT")
  -> stored in Profile.fontFamily
  -> read by TerminalBridge.fontFamily
  -> passed to rememberTerminalTypefaceResultFromStoredValue()
  -> resolves via TerminalFontProvider which detects bundled font
  -> Typeface.createFromAsset(context.assets, "fonts/MesloLGSNerdFont-Regular.ttf")
  -> passed as typeface to Terminal() composable
```

### Default Font for New Profiles

The `Profile` entity has `fontFamily: String? = null` (null = system default). To make Meslo the default for new profiles:
- Change the default in `Profile` entity: `val fontFamily: String? = "MESLO_NERD_FONT"`
- OR set the default in the profile creation logic (ViewModel/Repository)
- **Preferred:** Set in profile creation logic, not entity default. Changing the entity default would require a Room migration. Setting it in the creation code is zero-migration.

### Font Picker Integration

The font picker in the profile editor already shows `TerminalFont.entries`. Adding a new enum entry automatically makes it appear. The display name should be "Meslo LG S Nerd Font".

## Data Flow: Mouse Event Forwarding

### Touch Event Capture

The `Terminal` composable from termlib handles touch events internally. Currently, `onTerminalTap` is the only touch callback exposed, and it carries no coordinate information -- it just signals "the terminal was tapped."

**Two approaches:**

**Approach A (Preferred): Intercept touch at ConsoleScreen level.**
Wrap the `Terminal()` composable with a `Modifier.pointerInput` that intercepts tap and scroll gestures BEFORE they reach termlib's internal handling. This gives us raw pixel coordinates without modifying termlib.

```kotlin
Terminal(
    modifier = Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures { offset ->
                mouseEventHandler.onTap(offset.x, offset.y)
            }
        }
        .pointerInput(Unit) {
            detectVerticalDragGestures { _, dragAmount ->
                mouseEventHandler.onScroll(dragAmount)
            }
        },
    // ... other params
)
```

**Approach B: Request new callbacks from termlib.**
Add `onTerminalTapWithPosition` and `onTerminalScroll` callbacks to termlib's `Terminal` composable. This is cleaner but violates the constraint "no termlib changes."

**Approach A is correct** given the project constraint of no termlib modifications.

### Coordinate Translation

Mouse escape sequences require terminal row/column coordinates, not pixel coordinates. The translation needs:

- `charWidth` and `charHeight` from `TerminalBridge` (already exposed as public fields, set by `setFontSize()`)
- Terminal content offset (padding/insets applied by the `Terminal` composable)

```
column = floor(pixelX / charWidth) + 1   // 1-based
row    = floor(pixelY / charHeight) + 1   // 1-based
```

**Critical detail:** The `Terminal` composable may have internal padding or offset for the terminal content area. The pixel coordinates from `Modifier.pointerInput` are relative to the composable bounds, so any terminal-internal offset must be accounted for. This needs verification during implementation by inspecting the rendered terminal layout.

### Mouse Escape Sequence Encoding

The `MouseEventHandler` class encodes events using SGR extended mode (DECSET 1006), which is the modern standard supported by tmux, vim, nano, mc, and all contemporary terminal applications.

**SGR format:** `\x1b[<button;column;row{M|m}`
- `M` = press, `m` = release
- Button 0 = left click, 64 = scroll up, 65 = scroll down

Example sequences:
```
Left click at col 5, row 10:     \x1b[<0;5;10M  (press)  \x1b[<0;5;10m  (release)
Scroll up at col 5, row 10:     \x1b[<64;5;10M
Scroll down at col 5, row 10:   \x1b[<65;5;10M
```

### Write Path to Transport

Mouse escape sequences use the exact same write path as keyboard input:

```kotlin
// In MouseEventHandler or TerminalBridge:
bridge.transportOperations.trySend(
    TransportOperation.WriteData(escapeSequenceBytes)
)
```

The `transportOperations` Channel already serializes all writes (keyboard, resize, and now mouse) to maintain ordering. No new write infrastructure needed.

**Important:** `transportOperations` is private to `TerminalBridge`. The mouse handler needs either:
1. A public method on `TerminalBridge` like `writeMouseEvent(bytes: ByteArray)` that delegates to `transportOperations.trySend()`
2. Direct access via making the handler an inner component of `TerminalBridge`

**Preferred:** Add a public `fun writeToTransport(data: ByteArray)` method on `TerminalBridge`. This is a thin wrapper around the existing channel send. The `injectString` method already does something similar but goes through encoding; mouse events are raw bytes.

### Always-On Behavior

Per requirements, mouse events are always forwarded. Remote applications that have not enabled mouse reporting (via DECSET 1000/1002/1003) simply ignore the escape sequences. This is standard terminal behavior -- writing mouse escape sequences to a terminal that hasn't enabled mouse mode is harmless (the sequences are not echoed or interpreted).

**However:** There is a subtlety. If the remote terminal has NOT enabled mouse reporting, the escape sequence bytes `\x1b[<0;5;10M` will be interpreted as regular input by the terminal emulator, potentially causing garbled output. The correct behavior is to only send mouse sequences when the terminal emulator has received a DECSET 1000/1002/1003 from the remote application.

**This means the terminal emulator (termlib) needs to track mouse reporting mode state.** Since we cannot modify termlib, we have two options:

1. **Parse the output stream** for DECSET/DECRST 1000/1002/1003/1006 sequences in a passthrough filter to track state. This is fragile.
2. **Check if termlib exposes mouse mode state.** The `TerminalEmulator` object from termlib may already track this internally.

**Recommendation:** First check if `TerminalEmulator` from termlib exposes a `mouseMode` or similar property. If not, implement a lightweight escape sequence scanner on the data flowing from transport to terminal emulator (the `Relay` path or equivalent). This scanner only needs to detect DECSET/DECRST for modes 1000, 1002, 1003, and 1006.

**If neither is feasible without termlib changes:** Ship with always-send behavior and document that it may cause issues with applications that don't enable mouse reporting. In practice, most interactive terminal users run tmux or similar which does enable mouse mode. This is the pragmatic first iteration.

## Patterns to Follow

### Pattern 1: Font Source Prefix Convention
**What:** Store font source type as a string prefix in `Profile.fontFamily`
**When:** Adding any new font source
**Why:** Existing code already uses `custom:` and `local:` prefixes. The bundled Nerd Font should follow the same convention OR use a plain enum name since it's a first-class `TerminalFont` entry.

### Pattern 2: Transport Write Serialization
**What:** All data destined for the remote host flows through `TerminalBridge.transportOperations` Channel
**When:** Adding any new input source (mouse events)
**Why:** The channel ensures strict ordering of keyboard input, mouse events, and resize commands. Writing directly to `transport.write()` from multiple threads would cause race conditions.

### Pattern 3: Composable State from Bridge
**What:** `TerminalBridge` exposes `StateFlow` properties consumed by Compose UI
**When:** UI needs to react to bridge state changes
**Example:** `bridge.fontSizeFlow`, `bridge.fontFamily` -- follow this pattern for any new observable bridge state.

## Anti-Patterns to Avoid

### Anti-Pattern 1: Modifying termlib
**What:** Adding callbacks, properties, or behavior to the external `org.connectbot:termlib` library
**Why bad:** The termlib library is a separate dependency with its own release cycle. Changes would require forking and maintaining a custom build.
**Instead:** Intercept at the app layer (Compose modifiers for touch, passthrough parsers for escape sequence state).

### Anti-Pattern 2: Multiple Transport Write Paths
**What:** Writing mouse escape sequences directly to `transport.write()` bypassing the `transportOperations` channel
**Why bad:** Race conditions with keyboard input; mouse click bytes could interleave with multi-byte key sequences
**Instead:** Always route through `TerminalBridge.transportOperations`

### Anti-Pattern 3: Hardcoding Font File Paths
**What:** Scattering `"fonts/MesloLGSNerdFont-Regular.ttf"` across multiple files
**Why bad:** Font file names may change; difficult to update
**Instead:** Define asset paths as constants in the `TerminalFont` enum entry or a companion object

## Integration Points Summary

### Font Feature -- Files to Modify

| File | Change |
|------|--------|
| `app/src/main/assets/fonts/` | NEW: Meslo LG S Nerd Font TTF files |
| `util/TerminalFont.kt` | Add `MESLO_NERD_FONT` enum entry with `displayName` and asset path |
| `util/TerminalFontProvider.kt` | Add asset-loading path for bundled fonts (check before Google Fonts request) |
| `util/TerminalFontCompose.kt` | Handle bundled font in `rememberTerminalTypefaceResultFromStoredValue` |
| Profile creation logic | Set `MESLO_NERD_FONT` as default `fontFamily` for new profiles |

### Mouse Feature -- Files to Modify or Create

| File | Change |
|------|--------|
| `service/MouseEventHandler.kt` | NEW: Coordinate translation + SGR escape sequence encoding |
| `service/TerminalBridge.kt` | Add `writeToTransport(ByteArray)` public method; expose `charWidth`/`charHeight` as needed |
| `ui/screens/console/ConsoleScreen.kt` | Add `Modifier.pointerInput` for tap and scroll gesture detection |
| Possibly: escape sequence state tracker | NEW: Track DECSET 1000/1002/1003/1006 state from remote output |

## Build Order Implications

**Font and mouse are fully independent.** They share no code paths, no data structures, and no UI components. They can be built in parallel or in either order.

**Recommended order: Font first, then mouse.** Rationale:
1. **Font is simpler** -- fewer moving parts, well-understood integration points, no protocol-level concerns. Estimated: 1-2 days.
2. **Font delivers immediate visible value** -- users see Nerd Font glyphs working immediately.
3. **Mouse is more complex** -- coordinate translation edge cases, escape sequence state tracking, interaction with termlib's touch handling. Estimated: 3-5 days.
4. **Mouse has more unknowns** -- how `Modifier.pointerInput` interacts with termlib's internal touch handling needs experimentation. The DECSET state tracking question may require investigation.

**Within Font:**
1. Add TTF assets and enum entry
2. Wire asset loading in provider
3. Set as default for new profiles
4. Test in font picker and terminal rendering

**Within Mouse:**
1. Build `MouseEventHandler` with SGR encoding (unit-testable, no Android dependencies)
2. Add `writeToTransport` to `TerminalBridge`
3. Wire tap detection in `ConsoleScreen` with `Modifier.pointerInput`
4. Wire scroll detection
5. Investigate and implement DECSET state tracking (if needed)
6. End-to-end test with tmux/nano/vim

## Scalability Considerations

| Concern | Impact | Mitigation |
|---------|--------|------------|
| Font asset size (~1-2MB) | APK size increase | Single variant (Regular) may suffice for terminal use; Bold/Italic optional |
| Mouse event rate | Rapid scroll could flood transport | Debounce/throttle scroll events; batch multiple scroll ticks into single writes |
| Coordinate accuracy | Font size changes or terminal resize during gesture | Re-read `charWidth`/`charHeight` on each event; they are already updated by `setFontSize()` |

## Sources

- ConnectBot codebase analysis (direct code inspection, 2026-04-15)
- Existing font system: `TerminalFont.kt`, `TerminalFontProvider.kt`, `TerminalFontCompose.kt`, `LocalFontProvider.kt`
- Transport write path: `TerminalBridge.kt` `transportOperations` Channel
- Touch handling: `ConsoleScreen.kt` `onTerminalTap` callback
- Mouse escape sequence format: XTerm control sequences specification (DECSET 1000/1006, SGR extended mouse mode)
- Project constraints from `.planning/PROJECT.md`
