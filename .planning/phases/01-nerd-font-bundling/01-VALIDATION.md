---
phase: 1
slug: nerd-font-bundling
status: draft
nyquist_compliant: false
wave_0_complete: false
created: 2026-04-15
---

# Phase 1 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | JUnit 4.13.2 + Robolectric 4.16.1 |
| **Config file** | `app/build.gradle.kts` (existing) |
| **Quick run command** | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFont*"` |
| **Full suite command** | `./gradlew testOssDebugUnitTest` |
| **Estimated runtime** | ~30 seconds (quick), ~120 seconds (full) |

---

## Sampling Rate

- **After every task commit:** Run `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFont*" --tests "org.connectbot.data.entity.Profile*"`
- **After every plan wave:** Run `./gradlew testOssDebugUnitTest`
- **Before `/gsd-verify-work`:** Full suite must be green
- **Max feedback latency:** 30 seconds

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 01-01-01 | 01 | 1 | FONT-01 | — | N/A | unit | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFontProviderTest"` | ❌ W0 | ⬜ pending |
| 01-01-02 | 01 | 1 | FONT-03 | — | N/A | unit | `./gradlew testOssDebugUnitTest --tests "org.connectbot.util.TerminalFontTest"` | ❌ W0 | ⬜ pending |
| 01-01-03 | 01 | 1 | FONT-02 | — | N/A | unit | `./gradlew testOssDebugUnitTest --tests "org.connectbot.data.entity.ProfileDefaultTest"` | ❌ W0 | ⬜ pending |
| 01-01-04 | 01 | 1 | FONT-04 | — | N/A | manual | Visual verification with Powerlevel10k prompt | N/A | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 Requirements

- [ ] `app/src/test/java/org/connectbot/util/TerminalFontTest.kt` — covers FONT-03 (enum resolution, display names, `fromName()`)
- [ ] `app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt` — covers FONT-01 (asset font loading via Robolectric)
- [ ] `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` — covers FONT-02 (default profile font family)

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Nerd Font glyphs render at correct single-cell width | FONT-04 | Requires visual inspection of terminal rendering with Powerlevel10k prompt | 1. Connect to a host running Powerlevel10k. 2. Verify icons display correctly without overlap or gaps. 3. Check in both portrait and landscape orientation. |

---

## Validation Sign-Off

- [ ] All tasks have `<automated>` verify or Wave 0 dependencies
- [ ] Sampling continuity: no 3 consecutive tasks without automated verify
- [ ] Wave 0 covers all MISSING references
- [ ] No watch-mode flags
- [ ] Feedback latency < 30s
- [ ] `nyquist_compliant: true` set in frontmatter

**Approval:** pending
