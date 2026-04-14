# Feature Research

**Domain:** Android terminal emulator font bundling and mouse event forwarding
**Researched:** 2026-04-15
**Confidence:** HIGH

## Feature Landscape

### Table Stakes (Users Expect These)

Features users assume exist in a modern Android terminal/SSH client. Missing these means users switch to Termux, Termius, or JuiceSSH.

| Feature | Why Expected | Complexity | Notes |
|---------|--------------|------------|-------|
| Bundled Nerd Font (Meslo LG S) | Termius bundles Meslo, JetBrains Mono, Fira Code as Nerd Font variants. Termux has one-command Nerd Font install. p10k/starship users need glyphs out of the box. | LOW | Bundle as TTF asset (~1-2MB). ConnectBot already has `LocalFontProvider` for loading from internal storage -- use similar path for asset fonts. |
| Font picker with Nerd Font option | Termius, JuiceSSH, and Termux all let users choose from multiple fonts. ConnectBot already has `TerminalFont` enum with 10 Google Fonts options + custom font import via `LocalFontProvider`. | LOW | Add bundled Nerd Font as a new entry alongside existing Google Fonts options. Existing `TerminalFontProvider` + `LocalFontProvider` infrastructure handles this. |
| Nerd Font as default for new connections | Users installing ConnectBot for p10k expect it to "just work". Termius defaults to a Nerd Font. | LOW | Change default in `TerminalFont` or host preferences. Existing connections keep their current font. |
| Basic mouse click forwarding (DECSET 1000) | Termux and Termius both forward taps as mouse clicks. Remote apps (tmux, vim, mc, nano) expect mouse click events when they enable mouse reporting. | MEDIUM | Intercept taps in touch handler, translate pixel position to terminal row/column, emit `\x1b[M` escape sequence with button + coordinates to transport stream. Must respect whether remote app has enabled mouse reporting. |
| Scroll gesture as mouse wheel events | Termux forwards swipe-up/down as mouse scroll. tmux `set -g mouse on` expects scroll events. This is the most common touch-to-mouse interaction. | MEDIUM | Translate vertical fling/swipe gestures into mouse wheel up/down escape sequences. Needs threshold tuning to distinguish scroll from tap. |
| SGR extended mouse encoding (DECSET 1006) | Modern apps (tmux 2.1+, vim 8+, neovim) use SGR encoding (`CSI < Cb;Cx;Cy M/m`) because it supports coordinates > 223. Termux supports this. | LOW | Once basic mouse is implemented, SGR is a format change in the escape sequence encoder. The format is `\x1b[<Cb;Cx;Cy{M|m}`. Should be the default encoding when app requests it via DECSET 1006. |

### Differentiators (Competitive Advantage)

Features that go beyond what competitors commonly offer, or that ConnectBot can do better.

| Feature | Value Proposition | Complexity | Notes |
|---------|-------------------|------------|-------|
| Zero-config Nerd Font (works immediately after install) | Termux requires manual font install or Termux:Styling add-on. ConnectBot can ship with Meslo LG S as the default -- no configuration needed for p10k. | LOW | Strongest differentiator vs Termux for the "SSH into my server with p10k" use case. Termius does this, but it's a paid app. |
| Font size via pinch-to-zoom | Termius supports pinch-to-zoom for font size. ConnectBot currently uses volume keys. Adding pinch gesture is natural on touch. | MEDIUM | Requires gesture detector in terminal view that doesn't conflict with mouse event forwarding. Scale factor maps to font size change. |
| Per-host font selection | ConnectBot's existing host preferences architecture supports per-host settings. Competitors mostly have global font settings. | LOW | Already partially implemented -- host editor has font field. Just need to ensure bundled Nerd Font is available in the per-host picker. |
| Graceful mouse/selection mode coexistence | Termux has a known issue where mouse tracking blocks text selection/scrollback (issue #4302). ConnectBot can solve this by using a modifier key or gesture to toggle between mouse-forward mode and selection mode. | MEDIUM | When remote app has mouse reporting enabled, taps forward as mouse events. Long-press or two-finger tap could switch to text selection mode. This is a UX advantage over Termux. |

### Anti-Features (Commonly Requested, Often Problematic)

Features that seem good but create problems. These align with PROJECT.md's "Out of Scope" section.

| Feature | Why Requested | Why Problematic | Alternative |
|---------|---------------|-----------------|-------------|
| Mouse drag / motion tracking (DECSET 1002/1003) | Full mouse protocol parity with desktop terminals | Touch drag on mobile conflicts with scrolling, text selection, and gesture navigation. Termux's implementation causes usability issues. Motion events generate massive escape sequence traffic. | Implement only click (1000) and wheel events. Apps that need motion tracking are rare on mobile SSH use cases. Revisit if user demand emerges. |
| Right-click via long-press | Desktop parity for context menus in vim/mc | Long-press is already used for text selection on Android. Overloading it creates UX confusion. | Keep long-press for text selection. Middle-click (paste) is more useful and can be mapped to a toolbar button. |
| User-installable font directory (like Termux ~/.termux/font.ttf) | Power users want arbitrary fonts | ConnectBot already has `LocalFontProvider` with file-picker import. A magic directory path adds filesystem complexity and conflicts with Android's scoped storage. | Use the existing file-picker import flow via `LocalFontProvider.importFont()`. |
| Mouse event toggle in settings | Some users don't want mouse forwarding | When mouse reporting is off (remote app hasn't sent DECSET 1000), touch behaves normally (scroll, select). When reporting is on, the remote app explicitly asked for mouse events. Always-on is correct behavior -- the remote app controls it. | No toggle needed. Document that mouse events only forward when the remote app requests them via DECSET escape sequences. |
| Bundling multiple Nerd Font families | More font choices | Each Nerd Font is 1-2MB. Bundling 5+ fonts adds 5-10MB to APK. Google Fonts doesn't carry Nerd Font variants. | Bundle only Meslo LG S (the p10k recommendation). Users wanting other Nerd Fonts can import via file picker. |
| Physical mouse/trackpad support | Bluetooth keyboard+mouse users | Different input path (MotionEvent from external device vs touch). Separate concern that shouldn't block touch mouse forwarding. | Implement as a separate feature later. The escape sequence generation can be shared, but input detection is different. |

## Feature Dependencies

```
[Bundled Nerd Font asset]
    └──requires──> [Asset font loading in LocalFontProvider]
                       └──enables──> [Nerd Font as default for new hosts]
                                         └──enables──> [Per-host font in picker]

[Pixel-to-cell coordinate mapping]
    └──requires──> [Terminal cell dimensions from font metrics]
    └──enables──> [Mouse click forwarding (DECSET 1000)]
                      └──enables──> [SGR extended encoding (DECSET 1006)]
                      └──enables──> [Scroll gesture as wheel events]

[Mouse reporting state tracking]
    └──requires──> [DECSET escape sequence parsing in termlib or app layer]
    └──enables──> [Mouse click forwarding]
    └──enables──> [Mouse/selection mode coexistence]
```

### Dependency Notes

- **Bundled Nerd Font requires asset font loading:** The existing `LocalFontProvider` loads from internal storage (`context.filesDir/fonts/`). Bundled assets load from `context.assets`. Need a small adapter to load from assets and present through the same `Typeface` interface.
- **Mouse click forwarding requires coordinate mapping:** Terminal cell dimensions (character width/height in pixels) must be known to translate a tap at pixel (x, y) to terminal cell (col, row). This depends on the current font and font size.
- **Mouse reporting state tracking requires DECSET parsing:** The app must know whether the remote has sent DECSET 1000/1002/1003/1006. If termlib doesn't expose this state, the app layer needs to monitor the escape sequence stream for these mode changes. This is the riskiest dependency -- it may require understanding termlib's escape sequence processing.
- **Mouse/selection coexistence depends on reporting state:** The app can only distinguish "forward tap as click" from "start text selection" if it knows whether mouse reporting is active.

## MVP Definition

### Launch With (v1)

Minimum viable delivery -- what satisfies the PROJECT.md requirements.

- [x] Bundle Meslo LG S Nerd Font as app asset -- core value proposition for p10k
- [x] Set Meslo LG S as default font for new connections -- zero-config experience
- [x] Add Meslo LG S to font picker -- preserves user choice
- [x] Forward screen taps as mouse left-click (DECSET 1000 + SGR 1006) -- enables tmux/vim mouse
- [x] Forward scroll gestures as mouse wheel up/down -- enables tmux scroll

### Add After Validation (v1.x)

Features to add once core mouse and font work correctly.

- [ ] Mouse/selection mode toggle gesture -- improves UX when mouse reporting is active
- [ ] Pinch-to-zoom font size -- natural touch interaction
- [ ] Button motion tracking (DECSET 1002) -- needed for tmux pane resize by drag

### Future Consideration (v2+)

Features to defer until demand is clear.

- [ ] Physical mouse/trackpad forwarding -- different input path, separate milestone
- [ ] Additional bundled Nerd Font families -- APK size concern, low incremental value
- [ ] Mouse drag selection in remote apps -- complex touch disambiguation

## Feature Prioritization Matrix

| Feature | User Value | Implementation Cost | Priority |
|---------|------------|---------------------|----------|
| Bundle Meslo LG S Nerd Font | HIGH | LOW | P1 |
| Nerd Font as default | HIGH | LOW | P1 |
| Font picker integration | MEDIUM | LOW | P1 |
| Mouse click forwarding (DECSET 1000) | HIGH | MEDIUM | P1 |
| SGR mouse encoding (DECSET 1006) | HIGH | LOW | P1 |
| Scroll as wheel events | HIGH | MEDIUM | P1 |
| Mouse/selection coexistence | MEDIUM | MEDIUM | P2 |
| Pinch-to-zoom font size | MEDIUM | MEDIUM | P2 |
| Button motion tracking (DECSET 1002) | LOW | MEDIUM | P3 |
| Physical mouse support | LOW | MEDIUM | P3 |

**Priority key:**
- P1: Must have for this milestone
- P2: Should have, add when possible
- P3: Nice to have, future consideration

## Competitor Feature Analysis

| Feature | Termux | Termius | JuiceSSH | ConnectBot (current) | ConnectBot (planned) |
|---------|--------|---------|----------|---------------------|---------------------|
| Bundled Nerd Fonts | No (manual install or Styling add-on) | Yes (Meslo, JetBrains, Fira as NF) | No (preset list, no NF) | No | Yes (Meslo LG S) |
| Font selection | Single font via ~/.termux/font.ttf | Multiple built-in + per-connection | 8 built-in fonts | 10 Google Fonts + custom import | 10 Google Fonts + custom import + bundled NF |
| Mouse click forwarding | Yes | Yes | No | No | Yes |
| Mouse scroll forwarding | Yes (swipe) | Yes | No | No | Yes |
| SGR mouse encoding | Yes | Unknown | N/A | No | Yes |
| Mouse/selection conflict | Known issue (#4302) | Unknown | N/A | N/A | Planned toggle gesture |
| Per-host font | No (global only) | Yes | No | Yes | Yes |
| Pinch-to-zoom | Volume keys only | Yes | Volume keys | Volume keys | Planned (P2) |
| Font import from file | Yes (file copy) | No | No (request only) | Yes (file picker) | Yes (file picker) |

## Sources

- Termux font mechanism: [termux-styling GitHub](https://github.com/termux/termux-styling), [Use custom fonts in Termux](https://gist.github.com/T4P4N/77b489d8e1b04ab2bd41ec71016bf759)
- Termux mouse issues: [Issue #4302 - mouse tracking blocks scrollback](https://github.com/termux/termux-app/issues/4302), [Issue #35 - mouse gestures](https://github.com/termux/termux-app/issues/35)
- Termux/tmux mouse bug: [tmux issue #1931 - reordered button events from touch](https://github.com/tmux/tmux/issues/1931)
- Termius fonts: [Custom fonts roadmap](https://ideas.termius.com/c/10-custom-fonts), [Android changelog](https://termius.com/changelog/android-changelog)
- ConnectBot font PRs: [PR #565 - Changing fonts](https://github.com/connectbot/connectbot/pull/565), [Issue #458 - Changing fonts](https://github.com/connectbot/connectbot/issues/458)
- ConnectBot mouse fork: [vx/connectbot PR #123 - keyboard and mouse support](https://github.com/vx/connectbot/pull/123)
- Mouse protocol reference: [XFree86 Control Sequences - DECSET mouse modes](https://www.xfree86.org/current/ctlseqs.html)
- JuiceSSH fonts: [JuiceSSH changelog](https://juicessh.com/changelog)

---
*Feature research for: Android terminal emulator font bundling and mouse event forwarding*
*Researched: 2026-04-15*
