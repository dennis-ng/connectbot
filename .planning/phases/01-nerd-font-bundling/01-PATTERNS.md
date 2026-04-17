# Phase 01: Nerd Font Bundling - Pattern Map

**Mapped:** 2026-04-15
**Files analyzed:** 8 (4 modify, 1 new asset, 3 new tests)
**Analogs found:** 8 / 8

## File Classification

| New/Modified File | Role | Data Flow | Closest Analog | Match Quality |
|-------------------|------|-----------|----------------|---------------|
| `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf` | config (static asset) | file-I/O | N/A (binary asset) | N/A |
| `app/src/main/java/org/connectbot/util/TerminalFont.kt` | utility (enum) | transform | Self (existing file) | exact |
| `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt` | service (font loading) | request-response | `LocalFontProvider.kt` lines 79-98 | role-match |
| `app/src/main/java/org/connectbot/util/TerminalFontCompose.kt` | utility (Compose hook) | request-response | Self lines 144-158 (local font branch) | exact |
| `app/src/main/java/org/connectbot/data/entity/Profile.kt` | model (Room entity) | CRUD | Self (existing file) | exact |
| `app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt` | component (Compose UI) | request-response | Self lines 287-357 (`FontFamilySelector`) | exact |
| `app/src/test/java/org/connectbot/util/TerminalFontTest.kt` | test | N/A | `data/entity/PubkeyEntityTest.kt` | role-match |
| `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` | test | N/A | `data/entity/PubkeyEntityTest.kt` | exact |
| `app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt` | test | N/A | `data/entity/PubkeyEntityTest.kt` | role-match |

## Pattern Assignments

### `app/src/main/java/org/connectbot/util/TerminalFont.kt` (utility, enum modification)

**Analog:** Self -- add new enum entry following existing pattern

**Enum entry pattern** (lines 24-38):
```kotlin
enum class TerminalFont(
    val displayName: String,
    val googleFontName: String
) {
    SYSTEM_DEFAULT("Default (Monospace)", ""),
    JETBRAINS_MONO("JetBrains Mono", "JetBrains Mono"),
    FIRA_CODE("Fira Code", "Fira Code"),
    // ... etc
}
```

**Key change:** Add an `assetPath: String? = null` constructor parameter to the enum. The new `MESLO_LGS_NF` entry uses `assetPath` while all existing entries default to `null`. This avoids modifying every existing entry.

**Companion object patterns to update** (lines 84-89 -- `getGoogleFontName`):
```kotlin
fun getGoogleFontName(storedValue: String?): String {
    if (storedValue.isNullOrBlank()) return ""
    if (storedValue.startsWith(CUSTOM_PREFIX)) {
        return storedValue.removePrefix(CUSTOM_PREFIX)
    }
    return fromName(storedValue)?.googleFontName ?: ""
}
```
This method returns `""` for fonts with blank `googleFontName`, which triggers fallback-to-MONOSPACE in the Compose loading path. The new entry must be handled before this path is reached.

**New companion methods needed:**
- `isBundledFont(storedValue: String?): Boolean` -- check if `fromName(storedValue)?.assetPath != null`
- `getBundledAssetPath(storedValue: String?): String?` -- return the `assetPath` for a stored value

---

### `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt` (service, font loading modification)

**Analog:** `LocalFontProvider.kt` lines 79-98 (local file font loading with cache)

**Local font loading pattern to adapt** (`LocalFontProvider.kt` lines 79-98):
```kotlin
fun loadFont(fileName: String): Typeface? {
    // Check cache first
    fontCache[fileName]?.let { return it }

    val fontFile = File(fontsDir, fileName)
    if (!fontFile.exists()) {
        Log.w(TAG, "Font file not found: $fileName")
        return null
    }

    return try {
        val typeface = Typeface.createFromFile(fontFile)
        if (typeface != null) {
            fontCache[fileName] = typeface
        }
        typeface
    } catch (e: Exception) {
        Log.e(TAG, "Failed to load font: $fileName", e)
        null
    }
}
```

**Adapt to asset loading:** Replace `Typeface.createFromFile()` with `Typeface.createFromAsset(context.assets, assetPath)`. Reuse the existing `fontCache` ConcurrentHashMap with a `"bundled:"` prefix key to avoid collisions.

**Existing cache pattern** (`TerminalFontProvider.kt` lines 49, 67-72):
```kotlin
private val fontCache = ConcurrentHashMap<String, Typeface>()

// Cache key convention
val cacheKey = googleFontName.lowercase()
fontCache[cacheKey]?.let {
    return@withContext it
}
```

**Methods to add/modify:**
- New: `suspend fun loadBundledFontSuspend(assetPath: String): Typeface` -- asset loading with cache
- Modify: `loadFontSuspend(font: TerminalFont)` (line 164) -- add branch for `font.assetPath != null` before Google Fonts path
- Modify: `loadFontFromStoredValueSuspend(storedValue: String?)` (line 188) -- add bundled font check before `getGoogleFontName` call

**Error handling pattern** (`TerminalFontProvider.kt` lines 101-105):
```kotlin
override fun onTypefaceRequestFailed(reason: Int) {
    Timber.w("Font request failed for $googleFontName: $reason")
    if (continuation.isActive) {
        continuation.resume(Typeface.MONOSPACE)
    }
}
```
Bundled font loading should follow the same pattern: return `Typeface.MONOSPACE` on failure, log with `Timber.e`.

**Logging convention** (`TerminalFontProvider.kt` line 95):
```kotlin
Timber.d("Font loaded: $googleFontName")
```

---

### `app/src/main/java/org/connectbot/util/TerminalFontCompose.kt` (utility, Compose hook modification)

**Analog:** Self -- the local font branch in `rememberTerminalTypefaceResultFromStoredValue()` (lines 144-158)

**Local font branch pattern to copy** (lines 144-158):
```kotlin
// Check if it's a local font
if (LocalFontProvider.isLocalFont(storedValue)) {
    val fileName = LocalFontProvider.getLocalFontFileName(storedValue)
    Timber.d("Local font detected, fileName: $fileName")
    if (fileName != null) {
        val loadedTypeface = localFontProvider.getTypeface(fileName, fallback)
        typeface = loadedTypeface
        loadFailed = loadedTypeface == fallback
    } else {
        typeface = fallback
        loadFailed = true
    }
    isLoading = false
    return@LaunchedEffect
}
```

**Key change:** Insert a new branch BEFORE the local font check (or after it but before the Google Fonts path at line 161) that checks `TerminalFont.isBundledFont(storedValue)` and loads via `Typeface.createFromAsset()`. Same state-setting pattern: set `typeface`, `loadFailed`, `isLoading`, then `return@LaunchedEffect`.

**The Google Fonts path that must NOT be reached for bundled fonts** (lines 161-172):
```kotlin
// Handle Google Fonts (preset or custom)
val googleFontName = TerminalFont.getGoogleFontName(storedValue)
Timber.d("Google font name resolved: '$googleFontName'")
if (googleFontName.isBlank()) {
    Timber.d("Google font name is blank, using fallback")
    typeface = fallback
    isLoading = false
    // Not a failure if it's SYSTEM_DEFAULT
    loadFailed = storedValue != null &&
        storedValue != TerminalFont.SYSTEM_DEFAULT.name &&
        storedValue != TerminalFont.SYSTEM_DEFAULT.displayName
    return@LaunchedEffect
}
```
If the bundled font branch is not added, `MESLO_LGS_NF` will hit this path, resolve to blank `googleFontName`, and be treated as a failed load (Pitfall 5 from RESEARCH.md).

---

### `app/src/main/java/org/connectbot/data/entity/Profile.kt` (model, default update)

**Analog:** Self -- `createDefault()` at lines 88-91

**Current pattern** (lines 88-91):
```kotlin
companion object {
    fun createDefault(): Profile = Profile(
        id = 0,
        name = "Default"
    )
}
```

**Key change:** Add `fontFamily = "MESLO_LGS_NF"` to the `createDefault()` call. The `fontFamily` field already exists (line 64) with `null` default, meaning existing profiles are unaffected (D-08).

---

### `app/src/main/java/org/connectbot/ui/screens/profiles/ProfileEditorScreen.kt` (component, font picker ordering)

**Analog:** Self -- `FontFamilySelector` at lines 287-357

**Current preset options logic** (lines 297-304):
```kotlin
val presetOptions = if (BuildConfig.HAS_DOWNLOADABLE_FONTS) {
    TerminalFont.entries.map { font ->
        val displayName = getLocalizedFontDisplayName(font.name)
        displayName to font.name
    }
} else {
    listOf(getLocalizedFontDisplayName(TerminalFont.SYSTEM_DEFAULT.name) to TerminalFont.SYSTEM_DEFAULT.name)
}
```

**Key changes:**
1. Bundled fonts (those with `assetPath != null`) must ALWAYS appear regardless of `HAS_DOWNLOADABLE_FONTS` flag (Pitfall 2 from RESEARCH.md)
2. Bundled fonts should appear at the top, then SYSTEM_DEFAULT, then downloadable fonts alphabetically (D-06)

**New logic pattern:**
```kotlin
val bundledOptions = TerminalFont.entries
    .filter { it.assetPath != null }
    .map { getLocalizedFontDisplayName(it.name) to it.name }
val systemDefault = listOf(
    getLocalizedFontDisplayName(TerminalFont.SYSTEM_DEFAULT.name) to TerminalFont.SYSTEM_DEFAULT.name
)
val downloadableOptions = if (BuildConfig.HAS_DOWNLOADABLE_FONTS) {
    TerminalFont.entries
        .filter { it.assetPath == null && it != TerminalFont.SYSTEM_DEFAULT }
        .map { getLocalizedFontDisplayName(it.name) to it.name }
} else {
    emptyList()
}
val presetOptions = bundledOptions + systemDefault + downloadableOptions
```

---

### `app/src/test/java/org/connectbot/util/TerminalFontTest.kt` (test, NEW)

**Analog:** `app/src/test/java/org/connectbot/data/entity/PubkeyEntityTest.kt`

**Test file structure pattern** (PubkeyEntityTest.kt lines 1-23):
```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * ...
 */

package org.connectbot.data.entity

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class PubkeyEntityTest {

    @Test
    fun `equals compares ByteArray fields correctly`() {
        // ...
        assertThat(pubkey1).isEqualTo(pubkey2)
    }
}
```

**Conventions to follow:**
- Package: `org.connectbot.util`
- Imports: `org.assertj.core.api.Assertions.assertThat` + `org.junit.Test`
- Test method names: backtick-quoted descriptive strings
- Assertions: AssertJ fluent assertions (`assertThat(...).isEqualTo(...)`)
- No Robolectric needed for pure enum tests

**Tests to cover:**
- `fromName("MESLO_LGS_NF")` returns the new enum entry
- `fromName("MESLO_LGS_NF")` has correct `assetPath`
- `isBundledFont("MESLO_LGS_NF")` returns true
- `isBundledFont("JETBRAINS_MONO")` returns false
- `getDisplayName("MESLO_LGS_NF")` returns "MesloLGS NF"
- `isPresetFont("MESLO_LGS_NF")` returns true

---

### `app/src/test/java/org/connectbot/data/entity/ProfileDefaultTest.kt` (test, NEW)

**Analog:** `app/src/test/java/org/connectbot/data/entity/PubkeyEntityTest.kt`

**Same structure as above.** Package: `org.connectbot.data.entity`

**Tests to cover:**
- `Profile.createDefault().fontFamily` equals `"MESLO_LGS_NF"`
- `Profile.createDefault().name` equals `"Default"`

---

### `app/src/test/java/org/connectbot/util/TerminalFontProviderTest.kt` (test, NEW)

**Analog:** `app/src/test/java/org/connectbot/data/entity/PubkeyEntityTest.kt` (structure) + Robolectric pattern

**Additional test conventions for Robolectric:**
```kotlin
@RunWith(RobolectricTestRunner::class)
class TerminalFontProviderTest {
    // Robolectric provides a Context for asset loading
}
```

**Tests to cover (FONT-01):**
- Asset file exists and is loadable via `Typeface.createFromAsset()`
- `loadFontSuspend(TerminalFont.MESLO_LGS_NF)` returns a non-MONOSPACE Typeface
- Loaded font is cached after first load

---

## Shared Patterns

### License Header
**Source:** All `.kt` files in the project
**Apply to:** All new files
```kotlin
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
```

### Logging
**Source:** `TerminalFontProvider.kt` line 95, `TerminalFontCompose.kt` line 140
**Apply to:** All modified util files
```kotlin
Timber.d("Font loaded: $googleFontName")
Timber.e(e, "Failed to load bundled font: $assetPath")
Timber.w("Font request failed for $googleFontName: $reason")
```

### Error Handling (Font Loading)
**Source:** `TerminalFontProvider.kt` lines 100-105, `LocalFontProvider.kt` lines 90-98
**Apply to:** New bundled font loading code
- Catch `Exception` broadly
- Log with `Timber.e(e, message)`
- Return `Typeface.MONOSPACE` as fallback
- Never throw from font loading methods

### Font Cache Convention
**Source:** `TerminalFontProvider.kt` line 49, `LocalFontProvider.kt` line 33
**Apply to:** New bundled font loading path
```kotlin
private val fontCache = ConcurrentHashMap<String, Typeface>()
val cacheKey = googleFontName.lowercase()
fontCache[cacheKey]?.let { return it }
```

### Test Assertions
**Source:** `PubkeyEntityTest.kt` lines 20-21
**Apply to:** All new test files
```kotlin
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
```

## No Analog Found

| File | Role | Data Flow | Reason |
|------|------|-----------|--------|
| `app/src/main/assets/fonts/MesloLGS-NF-Regular.ttf` | static asset | file-I/O | Binary font file; no analog needed. The `app/src/main/assets/` directory does not yet exist and must be created. |

## Metadata

**Analog search scope:** `app/src/main/java/org/connectbot/`, `app/src/test/java/org/connectbot/`
**Files scanned:** 6 source files read in full, 1 grep search across UI screens
**Pattern extraction date:** 2026-04-15
