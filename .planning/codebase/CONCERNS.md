# Codebase Concerns

**Analysis Date:** 2026-04-15

## Tech Debt

**Deprecated ClipboardManager in TerminalKeyListener:**
- Issue: `android.text.ClipboardManager` (deprecated since API 11) is intentionally kept because migration to `android.content.ClipboardManager` was blocked by unresolved issues in certain scenarios.
- Files: `app/src/main/java/org/connectbot/service/TerminalKeyListener.kt` (line 22, 37-40)
- Impact: The comment acknowledges "Migration requires careful testing" — if the old behavior is incorrect or breaks in future Android releases the workaround is load-bearing and undocumented.
- Fix approach: Complete the migration to `android.content.ClipboardManager`, identify and resolve the original clipboard access issue with targeted testing.

**Terminal URL Scanner Commented Out:**
- Issue: The URL scanner (`scanForURLs()`) is entirely commented out. It builds a regex, but the scanning logic referencing the old buffer (`buffer!!`) is commented out with `// TODO(Terminal): replace URL scanner`.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 903-918)
- Impact: URL scanning returns an empty list always. The "Scan for URLs" UI option (`UrlScanDialog`) will never find any URLs.
- Fix approach: Re-implement URL scanning against the new `TerminalEmulator` API once selection/buffer access is exposed.

**Text Selection Fully Unimplemented:**
- Issue: Multiple `TODO(Terminal): implement selection area change` and `TODO(Terminal): copy current selection` comments indicate text selection in the terminal is not functional.
- Files: `app/src/main/java/org/connectbot/service/TerminalKeyListener.kt` (lines 230, 235, 287, 416, 427, 438, 449), `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (line 660)
- Impact: Users cannot select and copy text from the terminal using keyboard shortcuts or long-press gestures. A core SSH client feature is missing.
- Fix approach: Implement selection APIs in `TerminalEmulator`, then wire up `TerminalKeyListener` selection methods and the `ConsoleScreen` clipboard extraction path.

**Terminal Switching UI Not Implemented:**
- Issue: Multi-session switching via `HorizontalPager` (tabs/list) is replaced with a single-bridge direct display. Comment notes accessibility issues prevented proper implementation.
- Files: `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (lines 464-465)
- Impact: Multiple open SSH sessions cannot be switched between via swipe or tab UI. Users must navigate away and reopen connections.
- Fix approach: Design a tab strip or side panel for session switching that is accessible, as noted in the TODO comment.

**Bluetooth Fix Deferred in MainActivity:**
- Issue: `MainActivity` extends `AppCompatActivity` instead of `ComponentActivity` to work around issue https://issuetracker.google.com/issues/178855209 (BiometricPrompt requires FragmentManager from Compose). The underlying Google issue may be resolved.
- Files: `app/src/main/java/org/connectbot/ui/MainActivity.kt` (line 68-71)
- Impact: Extra Activity base class overhead; if the issue is resolved upstream, switching back to `ComponentActivity` would simplify the hierarchy.
- Fix approach: Check if the upstream issue is fixed (it was filed against AndroidX Biometric) and migrate back to `ComponentActivity`.

**In-Memory Sort Instead of DAO Query for Color Sort:**
- Issue: `getHosts(sortedByColor = true)` loads all hosts then sorts in memory with a comment `// TODO: Add a proper DAO query for this`.
- Files: `app/src/main/java/org/connectbot/data/HostRepository.kt` (lines 87-92)
- Impact: For large host lists, all hosts are loaded into memory to perform a simple sort. Minor performance waste; correctness is preserved.
- Fix approach: Add an `ORDER BY color` variant to `HostDao` and remove the in-memory sort.

**findHost() Loads All Hosts for Linear Search:**
- Issue: `findHost()` (called from `TransportFactory` via intent URI handling) loads all hosts twice (`hostDao.getAll()`) and does linear scans.
- Files: `app/src/main/java/org/connectbot/data/HostRepository.kt` (lines 378-403)
- Impact: URI-based connection launch (`ssh://` intent) is O(n) in the number of hosts. Should be negligible for normal use but scales poorly.
- Fix approach: Add a composite DAO query by `(protocol, hostname, username, port)` to push the lookup into SQLite.

**Blocking Repository Calls from Non-Background Context:**
- Issue: Several `runBlocking` wrappers are used for Java interop and for initialization paths inside `TerminalBridge` constructor and `SSH.connect()`, blocking whatever thread calls them (potentially the IO thread from a coroutine scope).
- Files:
  - `app/src/main/java/org/connectbot/data/HostRepository.kt` (lines 122-364)
  - `app/src/main/java/org/connectbot/data/ColorSchemeRepository.kt` (lines 468-476)
  - `app/src/main/java/org/connectbot/data/PubkeyRepository.kt` (lines 89, 128)
  - `app/src/main/java/org/connectbot/data/ProfileRepository.kt` (lines 147, 155)
  - `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 195, 228-229, 384-385)
  - `app/src/main/java/org/connectbot/service/TerminalBridgePrompts.kt` (lines 43, 68, 90, 124)
- Impact: Risk of ANR if these blocking calls run on a thread that Android monitors. The `TerminalBridgePrompts` case is the most concerning because `runBlocking` waits indefinitely for user input.
- Fix approach: Convert `TerminalBridge` constructor-time DB reads to suspend functions, pass initialized data in; refactor prompt handling to use structured concurrency without `runBlocking`.

**`Pubkey` Lifetime Field Missing:**
- Issue: `TerminalManager.addKey()` has a comment noting `// Note: Pubkey entity doesn't have lifetime field yet / This functionality may need to be re-added if needed`.
- Files: `app/src/main/java/org/connectbot/service/TerminalManager.kt` (lines 498-499)
- Impact: Per-key auto-expiry (clearing decrypted key from memory after a time) is not implemented for non-biometric keys. Keys stay loaded until service stops.
- Fix approach: Add a `lifetimeSeconds` field to the `Pubkey` entity, populate `expiryJob` in `KeyHolder`, and honour it in `addKey()`.

**`mediaPlayer!!` Unsafe Non-Null Assertions:**
- Issue: `TerminalManager.enableMediaPlayer()` initializes `mediaPlayer = MediaPlayer()` then immediately uses `mediaPlayer!!` for configuration. If initialization throws before the `!!` calls, the crash message is misleading.
- Files: `app/src/main/java/org/connectbot/service/TerminalManager.kt` (lines 776-785, 800-801)
- Impact: Crash with `NullPointerException` if `MediaPlayer()` constructor fails or if `enableMediaPlayer` is called in the wrong state.
- Fix approach: Use a local `val player = MediaPlayer()` for configuration steps, assign to `mediaPlayer` only on success.

**`TerminalKeyListener.manager` Is Nullable:**
- Issue: `TerminalKeyListener` accepts `private val manager: TerminalManager?` but calls `manager?.pubkeyRepository` etc. through safe calls, silently dropping key events if manager is null.
- Files: `app/src/main/java/org/connectbot/service/TerminalKeyListener.kt` (line 42)
- Impact: Silent feature degradation — if the manager detaches unexpectedly, key presses are silently dropped without error.
- Fix approach: Make `manager` non-null or add explicit error handling/logging when manager is absent.

**`Thread.sleep(1000)` in SSH Authentication Loop:**
- Issue: After each failed authentication attempt, `Thread.sleep(1000)` is called in the SSH transport connect thread with the comment "sleep to make sure we dont kill system".
- Files: `app/src/main/java/org/connectbot/transport/SSH.kt` (line 929)
- Impact: Blocks the IO thread for 1 second per retry (up to `AUTH_TRIES` retries). Should use coroutine `delay()` instead.
- Fix approach: Replace `Thread.sleep(1000)` with `delay(1000)` inside the suspend function, or restructure authentication to be fully coroutine-based.

**`Deprecated FontSizeChangedListener` in TerminalBridge:**
- Issue: `fontSizeChangedListeners: MutableList<FontSizeChangedListener>` is marked `@Deprecated("Use fontSizeFlow instead")` but the list is still initialized and stored.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 169-170)
- Impact: Dead code that adds memory overhead and complexity. Listeners in the list are never notified since the flow is the current mechanism.
- Fix approach: Remove `fontSizeChangedListeners`, `FontSizeChangedListener` interface, and all callsites after verifying no remaining callers.

---

## Known Bugs

**URL Scan Always Returns Empty List:**
- Symptoms: Tapping "Scan for URLs" in the console shows no results regardless of terminal content.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 903-918)
- Trigger: User invokes the URL scanner from the console action menu.
- Workaround: None; user must manually type or copy URLs.

**Text Copy via Keyboard Shortcuts Non-Functional:**
- Symptoms: Selection keyboard shortcuts (e.g., Shift+arrow) in the terminal emit TODO log lines but perform no selection. "Copy selected text" action copies nothing.
- Files: `app/src/main/java/org/connectbot/service/TerminalKeyListener.kt` (lines 230, 287, 416-449)
- Trigger: Any keyboard selection shortcut in a connected terminal session.
- Workaround: None at the keyboard level; tap-and-hold selection may work through the `TerminalEmulator` composable depending on implementation.

**Telnet Buffer Overflow Possible:**
- Symptoms: Buffer resize logic in `TelnetProtocolHandler.java` has an inline comment `// FIXME: buffer overflows possible` on the resize line.
- Files: `app/src/main/java/de/mud/telnet/TelnetProtocolHandler.java` (line 375)
- Trigger: Large or rapid Telnet data causing multiple buffer resize events.
- Workaround: Unknown; Telnet is an unencrypted protocol with limited security value.

---

## Security Considerations

**Weak Key Derivation in `Encryptor` (SHA1PRNG + Low Iterations):**
- Risk: `Encryptor` uses `SHA1PRNG` as its RNG algorithm and derives keys with only 1000 SHA-256 iterations over a salt. This does not meet modern PBKDF standards (PBKDF2/bcrypt/Argon2). The salt is only 8 bytes.
- Files: `app/src/main/java/org/connectbot/util/Encryptor.kt` (lines 43, 52), `app/src/main/java/org/connectbot/util/PubkeyUtils.kt` (line 48, SALT_SIZE=8, ITERATIONS=1000)
- Current mitigation: AES-128 CBC cipher is used (not broken), but the KDF is the weak link.
- Recommendations: Migrate key derivation to `PBKDF2WithHmacSHA256` with at least 310,000 iterations (NIST 2023 recommendation), or use Android Keystore for new key protection. Increase salt to 16 bytes. Provide migration path for existing keys.

**DSA Key Support (ssh-dss) Should Be Deprecated in UI:**
- Risk: DSA keys are still offered as a key generation option with a fixed 1024-bit size, which is considered cryptographically weak and is disabled by default in OpenSSH 7.0+ servers.
- Files: `app/src/main/java/org/connectbot/ui/screens/generatepubkey/GeneratePubkeyViewModel.kt` (line 52), `app/src/main/java/org/connectbot/transport/SSH.kt` (lines 129, 151)
- Current mitigation: DSA remains usable for connecting to legacy servers, which is a valid use case for an SSH client.
- Recommendations: Mark DSA key generation as "Legacy" in the UI with a warning. Do not remove DSA authentication support (needed for old servers).

**RSA Minimum Key Size Allows 1024-bit:**
- Risk: RSA key generation allows keys as small as 1024 bits (`KeyType.RSA.minBits = 1024`), which is below current NIST recommendations (2048 minimum).
- Files: `app/src/main/java/org/connectbot/ui/screens/generatepubkey/GeneratePubkeyViewModel.kt` (line 51)
- Current mitigation: Default is 2048 bits, which is adequate.
- Recommendations: Raise `minBits` to 2048 for new key generation. Existing 1024-bit keys should still work for authentication to legacy servers.

**`android:allowBackup="true"` Without Full Encryption Guarantee:**
- Risk: The app uses `android:allowBackup="true"` with a custom `BackupAgent` that filters keys marked `allowBackup=false` and Android Keystore keys. However, password-protected keys with `allowBackup=true` (default) are backed up in encrypted form protected only by the weak `Encryptor` KDF.
- Files: `app/src/main/AndroidManifest.xml` (line 43), `app/src/main/java/org/connectbot/service/BackupAgent.kt`
- Current mitigation: `BackupAgent` actively excludes Keystore-backed and `allowBackup=false` keys.
- Recommendations: Document that backup security depends on the strength of each key's password. Consider warning users about backup security implications in settings.

**`WRITE_EXTERNAL_STORAGE` Permission Declared but Not Used:**
- Risk: `WRITE_EXTERNAL_STORAGE` is declared in the manifest but there are no usages of `getExternalFilesDir` or `Environment.getExternalStorageDirectory` in the main source. This may be a leftover from legacy code, or it may be used by a dependency.
- Files: `app/src/main/AndroidManifest.xml` (line 27)
- Current mitigation: On Android 10+, `WRITE_EXTERNAL_STORAGE` is ignored for scoped storage anyway. On Android 9 and earlier (minSdk=24) it may be active.
- Recommendations: Audit whether the permission is still needed. Remove it if unused; use `MediaStore` or `Storage Access Framework` if file export requires it.

---

## Performance Bottlenecks

**Blocking DB Reads in `TerminalBridge` Constructor:**
- Problem: `TerminalBridge` constructor synchronously calls `getByIdOrDefaultBlocking()`, `getColorsForSchemeBlocking()`, and `getDefaultColorsForSchemeBlocking()` before the connection is even started.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 195, 228-229)
- Cause: Java interop blocking wrappers are called from the constructor where coroutine scope is not yet available.
- Improvement path: Pass pre-fetched `Profile` and `ColorScheme` data as constructor parameters, loaded by the `TerminalManager` before creating the bridge.

**Color Scheme Load on Profile Change Blocks IO Thread:**
- Problem: Profile observation in `TerminalBridge` calls `getColorsForSchemeBlocking` on every profile change, blocking the collecting coroutine.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (lines 384-385)
- Cause: `runBlocking` inside a `launch(dispatchers.io)` block.
- Improvement path: Replace with a proper suspend call to `getSchemeColors()`.

**Migration Verification Does N+1 DB Queries:**
- Problem: `verifyMigration()` calls `roomDatabase.hostDao().getAll()`, then for each host calls `roomDatabase.portForwardDao().getByHost(host.id)` in a loop — a classic N+1 query pattern.
- Files: `app/src/main/java/org/connectbot/data/migration/DatabaseMigrator.kt` (lines 743-748)
- Cause: Convenience over efficiency in verification code.
- Improvement path: Add a `getCountByHost()` DAO method or load all port forwards in one query and group by host ID. This only runs once at migration time, so impact is limited.

---

## Fragile Areas

**`TerminalManager` Bridge List Uses Mixed Synchronization:**
- Files: `app/src/main/java/org/connectbot/service/TerminalManager.kt` (lines 85-90, 295-333, 437-460, 883-930)
- Why fragile: `_bridges` (ArrayList), `_disconnected` (ArrayList), `hostBridgeMap`, `nicknameBridgeMap`, and `pendingReconnect` are protected by `synchronized` blocks but use different lock objects (`_bridges`, `_disconnected`, `pendingReconnect`, `this`). Mixed synchronization primitives with a coroutine scope launching on `dispatchers.io` creates risk of subtle deadlock or missed updates if a lock is held while emitting to a `StateFlow`.
- Safe modification: Any change to bridge-list management must be tested under concurrent connect/disconnect conditions. Never emit to a `StateFlow` while holding a lock; collect updates outside `synchronized` blocks.
- Test coverage: No unit tests for `TerminalManager` connection/disconnection concurrency.

**Vendored Third-Party Code (keyczar, de.mud.telnet, IBM437):**
- Files:
  - `app/src/main/java/org/keyczar/jce/EcCore.java` (679 lines)
  - `app/src/main/java/de/mud/telnet/TelnetProtocolHandler.java` (766 lines)
  - `app/src/main/java/org/apache/harmony/niochar/charset/additional/IBM437.java`
- Why fragile: These are vendored (copy-pasted) libraries with no external dependency management. Security patches or bug fixes must be manually applied. `EcCore.java` has commented-out debug blocks. `TelnetProtocolHandler` has a documented FIXME for buffer overflow. `IBM437` has TODO comments about unsupported direct byte buffers.
- Safe modification: Treat these files as "do not touch unless absolutely necessary." Any modification requires careful regression testing of EC key operations, Telnet sessions, and IBM437 character encoding.
- Test coverage: None for these classes in the current test suite.

**`TerminalBridgePrompts.kt` Uses `runBlocking` for UI Interaction:**
- Files: `app/src/main/java/org/connectbot/service/TerminalBridgePrompts.kt` (lines 43, 68, 90, 124)
- Why fragile: Each prompt function calls `runBlocking { promptManager.request*() }` which blocks the calling thread indefinitely until the user responds. If the scope is cancelled while waiting, `CancellationException` is caught and silently returns null/false — this is the intended disconnect path. However, if cancellation is not propagated correctly, the thread blocks forever.
- Safe modification: Do not add new prompt types using this pattern. New prompt interactions should use the coroutine-based `PromptManager` directly with `suspend` functions.
- Test coverage: No tests for prompt timeout or cancellation behavior.

**`SSH.kt` — Monolithic Transport File (1,464 lines):**
- Files: `app/src/main/java/org/connectbot/transport/SSH.kt`
- Why fragile: Contains authentication, host key verification, jump host tunneling, agent forwarding, port forwarding, and connection lifecycle — all in one class. Multiple areas interact through shared mutable state (`connection`, `session`, `authenticated`, `connected`, `jumpConnections`).
- Safe modification: Test any SSH change against all authentication methods (password, pubkey, keyboard-interactive, agent, biometric), jump host connections, and port forward types. No unit tests cover this class directly.
- Test coverage: Zero unit or integration tests for SSH transport behavior.

---

## Scaling Limits

**In-Memory Loaded Keys (`loadedKeypairs` HashMap):**
- Current capacity: Unbounded; all loaded key pairs are held in memory as `KeyPair` objects in `TerminalManager.loadedKeypairs`.
- Limit: Memory pressure with very large RSA keys (16384-bit) or many simultaneously loaded keys.
- Scaling path: Implement the missing `lifetime` field on `Pubkey` to auto-evict keys, or evict keys on LRU basis.

---

## Dependencies at Risk

**`android.text.ClipboardManager` (Deprecated API 11):**
- Risk: This API may be removed in a future Android version. The intentional use in `TerminalKeyListener` has a blocking comment about migration difficulties.
- Impact: Clipboard paste from terminal keyboard row would break.
- Migration plan: Audit the original migration failure, then switch to `android.content.ClipboardManager` with proper testing.

**`SHA1PRNG` SecureRandom Provider:**
- Risk: Android has historically changed the behavior of `SHA1PRNG` (it was changed in Android 4.2 with an emergency security patch). Using a provider-specific algorithm name is not portable.
- Impact: Key encryption/decryption may silently fail or produce insecure output on future Android versions.
- Files: `app/src/main/java/org/connectbot/util/Encryptor.kt` (line 43)
- Migration plan: Use `new SecureRandom()` (no algorithm name) to get the platform default, which is always `SHA1PRNG` or stronger. Long-term, replace `Encryptor` entirely with a PBKDF2-based approach.

---

## Test Coverage Gaps

**SSH Transport and Authentication:**
- What's not tested: All of `SSH.kt` — connection, key authentication (RSA/DSA/EC/Ed25519), password auth, keyboard-interactive, agent forwarding, jump hosts, port forwarding.
- Files: `app/src/main/java/org/connectbot/transport/SSH.kt`
- Risk: Regressions in authentication methods go undetected until user reports.
- Priority: High

**TerminalManager Connection Lifecycle:**
- What's not tested: Service binding, bridge creation/destruction, concurrent connect/disconnect, network grace period, reconnect queue.
- Files: `app/src/main/java/org/connectbot/service/TerminalManager.kt`
- Risk: Subtle threading bugs in bridge management may cause sessions to leak or crash silently.
- Priority: High

**TerminalBridge Rendering and Prompt Handling:**
- What's not tested: Font size changes, color scheme application, prompt request/response flow, disconnect lifecycle.
- Files: `app/src/main/java/org/connectbot/service/TerminalBridge.kt`, `app/src/main/java/org/connectbot/service/TerminalBridgePrompts.kt`
- Risk: Color scheme or font changes may silently break without detection.
- Priority: Medium

**Telnet Protocol Handler:**
- What's not tested: `de.mud.telnet.TelnetProtocolHandler` (vendored). No tests for the documented buffer overflow scenario.
- Files: `app/src/main/java/de/mud/telnet/TelnetProtocolHandler.java`
- Risk: Telnet buffer overflow crash on malformed server data.
- Priority: Medium

**Encryptor / PubkeyUtils Key Encryption:**
- What's not tested: Encrypt/decrypt round-trip for key files, wrong password behavior, bad salt/iteration count handling.
- Files: `app/src/main/java/org/connectbot/util/Encryptor.kt`, `app/src/main/java/org/connectbot/util/PubkeyUtils.kt`
- Risk: Silent data corruption or incompatible format changes could make stored private keys unrecoverable.
- Priority: High

---

*Concerns audit: 2026-04-15*
