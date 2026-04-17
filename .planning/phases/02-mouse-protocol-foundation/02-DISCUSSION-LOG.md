# Phase 2: Mouse Protocol Foundation - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-04-18
**Phase:** 02-mouse-protocol-foundation
**Areas discussed:** Architecture, State Model, Reactivity, DECSET Interception

---

## Where Should Mouse State Live?

| Option | Description | Selected |
|--------|-------------|----------|
| In TerminalBridge | Add mouseState property to TerminalBridge alongside other terminal properties (fontSizeFlow, etc). Pros: centralized terminal state. Cons: couples protocol details to bridge. | |
| Separate MouseStateTracker component | New class tracks mouse state independently. Pros: focused responsibility, reusable in tests. Cons: another object to manage. | |
| As a wrapper around terminalEmulator | Intercept escape sequences between Relay and terminalEmulator. Pros: catches state changes at the source. Cons: tightly couples to termlib's behavior. | |
| You decide | I'll choose a pattern that fits the codebase conventions | ✓ |

**User's choice:** You decide
**Decision:** Mouse state lives in TerminalBridge as a StateFlow property, following the existing pattern for fontSizeFlow and progressState. Centralizes terminal state, provides reactive access for downstream phases.

---

## How Should Mouse State Be Represented?

| Option | Description | Selected |
|--------|-------------|----------|
| Boolean flag + separate encoding property | isMouseReportingEnabled: Boolean, mouseEncodingFormat: Enum(X11_NORMAL, SGR_EXTENDED). Simplest, clear separation. | |
| Sealed class for all states | MouseReportingState with Disabled, Enabled(X11_NORMAL), Enabled(SGR_EXTENDED). Type-safe, handles all cases. | |
| Single string tracking recent DECSET | Store the last DECSET command received (e.g. '1000', '1006') and infer state from it. Minimal overhead. | |
| You decide | I'll choose based on how it's used downstream | ✓ |

**User's choice:** You decide
**Decision:** Sealed class MouseReportingState with Disabled and Enabled(encoding) states. Type-safe, prevents querying encoding when disabled, covers all protocol states, extensible for future encoding formats.

---

## Should Mouse State Be Reactive (StateFlow) or Just Accessible?

| Option | Description | Selected |
|--------|-------------|----------|
| StateFlow (reactive) | Downstream phases observe changes via StateFlow<MouseState>. Enables UI updates or conditional behavior. Matches TerminalBridge pattern. | |
| Simple getter (fun getMouseState()) | Phases read state on-demand when handling touch events. Simpler, less overhead. Phase 3/4 just check state when needed. | |
| You decide | I'll decide based on how downstream phases will use it | ✓ |

**User's choice:** You decide
**Decision:** StateFlow for reactivity. Matches existing TerminalBridge patterns (fontSizeFlow, progressState), enables downstream phases to observe and react to state changes, provides clean Compose integration.

---

## How Should We Detect DECSET Sequences?

| Option | Description | Selected |
|--------|-------------|----------|
| Parse escape sequences in Relay before terminalEmulator | Relay inspects incoming bytes for DECSET/DECRESET patterns, updates state, then passes to terminalEmulator. Catches all sequences. | |
| Hook into terminalEmulator callbacks | termlib may expose callbacks or override points for escape sequences. Check if termlib has hooks we can use. | |
| Post-processing from ConsoleScreen or TerminalKeyListener | Query terminal emulator state after it's processed escapes (if termlib exposes this). Less proactive. | |
| You decide | I'll research termlib to see what's available | ✓ |

**User's choice:** You decide
**Decision:** Parse escape sequences in Relay before terminalEmulator.writeInput(). Relay has raw byte stream from transport, doesn't depend on termlib internals, gives us complete control over detection logic. Detect DECSET 1000/1002/1003/1006 and DECRESET patterns, extract encoding format, update bridge state before passing bytes to terminal emulator.

---

## Claude's Discretion

None — all gray areas resolved with explicit architectural decisions based on codebase patterns.

## Deferred Ideas

None — discussion stayed within phase scope

---

*Phase: 02-mouse-protocol-foundation*
*Context gathered: 2026-04-18*
