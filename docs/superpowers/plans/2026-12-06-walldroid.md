# Walldroid v1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build Walldroid v1, a native Android (Kotlin + Jetpack Compose) 1:1 edge-to-edge wallpaper editor with real device metrics, calibrated Homescreen/Lockscreen previews (simulated + optional screenshot overlay), Fullscreen/Fit/Safe-Area framing, linked or independent Home/Lock targets, direct `WallpaperManager` apply, gallery export, and Share/"Use as" external intent support.

**Architecture:** Single-activity edge-to-edge Compose app (`MainActivity`, `launchMode="singleTop"`, portrait-locked) backed by a shared pure-Kotlin geometry engine (`WallpaperGeometry`) consumed identically by both the Compose preview canvas and the offscreen `WallpaperRenderer`. Pure Kotlin modules (`geometry`, `imaging/PixelEffects`, `editor/IntentParser`, `editor/EditorViewModel`) isolate all math and state transitions for fast JVM unit tests with zero mocking frameworks, while thin Android adapters wrap `ImageDecoder`/`BitmapFactory`, `WallpaperManager`, `MediaStore`, and `SharedPreferences`.

**Tech Stack:** Kotlin 2.2.21, Android Gradle Plugin 8.13.2, Gradle 8.13 (wrapper), Jetpack Compose BOM 2026.03.01 (`material3`, `ui`, `material-icons-extended`), AndroidX `core-ktx:1.16.0`, `activity-compose:1.10.1`, `lifecycle-viewmodel-compose:2.9.4`, `lifecycle-runtime-compose:2.9.4`, `window:1.4.0`, `exifinterface:1.4.1`, JUnit 4.13.2, `kotlinx-coroutines-test:1.10.2`.

**Spec:** `docs/superpowers/specs/2026-12-06-walldroid-design.md`

## Global Constraints

- `minSdk = 26` (Android 8.0), `compileSdk = 36`, `targetSdk = 36`, Java/Kotlin JVM target `17` (compiled with preinstalled OpenJDK 21).
- Package / `applicationId`: `com.lukaop.walldroid`, orientation locked to `portrait`, edge-to-edge enabled with `layoutInDisplayCutoutMode = SHORT_EDGES` (API 28–29) / `ALWAYS` (API 30+).
- Permissions: only `<uses-permission android:name="android.permission.SET_WALLPAPER" />` — zero storage read/write permissions; Photo Picker (`PickVisualMedia`) for picking, `MediaStore` (`Pictures/Walldroid`) for API 29+ gallery save, and `CreateDocument` SAF fallback for API 26–28.
- Calibration & overlay screenshots persist locally (`SharedPreferences` + resized copies in `context.filesDir` as `overlay_home.jpg` / `overlay_lock.jpg`); wallpaper editing session is ephemeral in memory (`ViewModel`) with no full-res photo copies persisted to disk.
- Strict WYSIWYG parity: `WallpaperGeometry.computeDrawRect(...)` drives both Compose preview and offscreen `Bitmap(widthPx, heightPx)` export; preview overlays (simulated guides or screenshots) are never drawn into the exported/applied `Bitmap`.
- Blur parity across API 26–36: pure-Kotlin StackBlur on a downscaled copy (`maxEdge = 200`), reusing the exact same blurred bitmap for both preview and export (no RenderScript, no NDK).
- All user-facing UI strings live in `app/src/main/res/values/strings.xml` in Brazilian Portuguese (`pt-BR`).

## Review Focus

1. **Inverted or collapsed calibration bounds (`top >= bottom`):** Extreme slider values for dock height/margin or lockscreen clock must never invert `SafeAreaRect` or cause division-by-zero / `NaN` in `FIT_SAFE_AREA`; `computeSafeArea` must clamp to at least 20% of `heightPx` (pinned in Task 1).
2. **Extreme aspect ratios and invalid zero-dimension images:** 6000×800 panoramas, tiny 64×64 icons, or broken 0×0 inputs must never produce `NaN`/`Infinity` transforms or `inSampleSize <= 0`, and corrupt images must surface a readable error without crashing (pinned in Tasks 1, 2, and 4).
3. **Linked `FIT_SAFE_AREA` parity & Unlink transition:** While Linked in `FIT_SAFE_AREA`, previewing Lockscreen and applying/saving to Home, Lock, or Both must all compute against `homeSafeArea`; unlinking must keep Home on `homeSafeArea` and refit Lock into `lockSafeArea` (`scale = 1f, offset = 0, 0`), whereas unlinking in `FILL_SCREEN`/`FIT_SCREEN` must preserve the exact `(scale, offsetX, offsetY)` visual crop (pinned in Task 4).
4. **Revoked external `ContentProvider` URIs & `onNewIntent` in Independent mode:** A `SecurityException` or failed stream read from an external Share/Attach URI must display a Snackbar error without wiping existing valid state; an incoming external image while in Independent mode must replace only the active tab without touching the other tab (pinned in Task 4).
5. **Degenerate inputs to `stackBlurArgb` and `extractDominantColor`:** `radius = 0`, `radius > width`, `1×1` image, or empty pixel arrays must never throw `ArrayIndexOutOfBoundsException`, and `extractDominantColor` must always return an opaque (`0xFF......`) ARGB color (pinned in Task 2).

---

### File Map

- Build & Manifest: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `gradle/wrapper/*`, `gradlew`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/{strings,themes,ic_launcher_background}.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- Geometry: `app/src/main/java/com/lukaop/walldroid/geometry/WallpaperGeometry.kt`
- Imaging: `app/src/main/java/com/lukaop/walldroid/imaging/{PixelEffects,ImageCodec,WallpaperRenderer,WallpaperOutput}.kt`
- Persistence: `app/src/main/java/com/lukaop/walldroid/data/CalibrationStore.kt`
- Editor State & Intents: `app/src/main/java/com/lukaop/walldroid/editor/{EditorState,IntentParser,EditorViewModel}.kt`
- UI & Activity: `app/src/main/java/com/lukaop/walldroid/ui/theme/Theme.kt`, `app/src/main/java/com/lukaop/walldroid/ui/canvas/{WallpaperCanvas,PreviewOverlay}.kt`, `app/src/main/java/com/lukaop/walldroid/ui/sheets/{CalibrationSheet,BackgroundAndApplySheets}.kt`, `app/src/main/java/com/lukaop/walldroid/ui/EditorScreen.kt`, `app/src/main/java/com/lukaop/walldroid/MainActivity.kt`

---

### Task 1: Project Scaffolding & Shared Geometry Engine (`WallpaperGeometry`)

**Files:**
- Create: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `gradle/wrapper/*`, `gradlew`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/values/ic_launcher_background.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- Create: `app/src/main/java/com/lukaop/walldroid/geometry/WallpaperGeometry.kt`
- Test: `app/src/test/java/com/lukaop/walldroid/geometry/WallpaperGeometryTest.kt`

**Interfaces:**
- Consumes: none
- Produces (in `com.lukaop.walldroid.geometry`):
  - `data class SizeF(val width: Float, val height: Float)`
  - `data class RectBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)` with computed `width`, `height`, `centerX`, `centerY`
  - `data class DeviceMetrics(val widthPx: Int, val heightPx: Int, val densityDpi: Int, val density: Float, val statusBarPx: Int, val navBarPx: Int, val cutoutRects: List<RectBounds> = emptyList())`
  - `data class CalibrationConfig(val dockHeightDp: Float, val dockBottomMarginDp: Float, val lockClockTopDp: Float, val lockClockHeightDp: Float, val lockBottomInsetDp: Float)` with `companion object { fun defaultsFor(metrics: DeviceMetrics): CalibrationConfig }`
  - `enum class ScreenTarget { HOME, LOCK }`
  - `enum class FramingMode { FILL_SCREEN, FIT_SCREEN, FIT_SAFE_AREA }`
  - `data class TransformState(val scale: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f)`
  - `object WallpaperGeometry`:
    - `fun computeSafeArea(metrics: DeviceMetrics, calibration: CalibrationConfig, target: ScreenTarget): RectBounds`
    - `fun computeBaseScale(source: SizeF, metrics: DeviceMetrics, safeArea: RectBounds, mode: FramingMode): Float`
    - `fun clampTransform(transform: TransformState, source: SizeF, metrics: DeviceMetrics, safeArea: RectBounds, mode: FramingMode): TransformState`
    - `fun applyGesture(current: TransformState, zoomDelta: Float, panDeltaX: Float, panDeltaY: Float, source: SizeF, metrics: DeviceMetrics, safeArea: RectBounds, mode: FramingMode): TransformState`
    - `fun computeDrawRect(source: SizeF, metrics: DeviceMetrics, safeArea: RectBounds, mode: FramingMode, transform: TransformState): RectBounds`

- [ ] **Step 1: Scaffold Gradle + Android project configuration and resources**

Create `.gitignore` (ignoring `.gradle/`, `build/`, `local.properties`, `.idea/`, `*.iml`), `settings.gradle.kts` (`rootProject.name = "walldroid"`, `include(":app")`), `gradle.properties` (`android.useAndroidX=true`, `kotlin.code.style=official`, `android.nonTransitiveRClass=true`), `gradle/libs.versions.toml` pinning the Tech Stack versions above, root `build.gradle.kts`, and `app/build.gradle.kts` (`applicationId = "com.lukaop.walldroid"`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, Compose enabled, JVM target 17). Create local `local.properties` (`sdk.dir=/opt/android-sdk`, gitignored) and generate the Gradle 8.13 wrapper via `gradle wrapper --gradle-version 8.13`.

Create `app/src/main/AndroidManifest.xml` declaring `<uses-permission android:name="android.permission.SET_WALLPAPER" />` and `.MainActivity` (`android:exported="true"`, `android:launchMode="singleTop"`, `android:screenOrientation="portrait"`, `android:theme="@style/Theme.Walldroid"`) with four `<intent-filter>` blocks: `MAIN`/`LAUNCHER`, `ACTION_SEND` (`image/*`), `ACTION_ATTACH_DATA` (`image/*`), and `ACTION_SET_WALLPAPER` (`DEFAULT`). Create minimal `strings.xml` (pt-BR), `themes.xml` (`Theme.Walldroid` extending `android:Theme.Material.NoActionBar` with transparent status/nav bars), and an adaptive vector launcher icon (`ic_launcher.xml` + foreground/background).

- [ ] **Step 2: Write failing JVM tests for `WallpaperGeometry`**

Create `app/src/test/java/com/lukaop/walldroid/geometry/WallpaperGeometryTest.kt`:

```kotlin
package com.lukaop.walldroid.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperGeometryTest {
    private val metrics = DeviceMetrics(
        widthPx = 1080,
        heightPx = 2400,
        densityDpi = 420,
        density = 2.625f,
        statusBarPx = 96,
        navBarPx = 63,
    )
    private val defaults = CalibrationConfig.defaultsFor(metrics)

    @Test
    fun defaultsMatchSpecValuesInDp() {
        assertEquals(96f, defaults.dockHeightDp, 0.01f)
        assertEquals(24f + 16f, defaults.dockBottomMarginDp, 0.1f)
        assertEquals((96f / 2.625f) + 56f, defaults.lockClockTopDp, 0.1f)
        assertEquals(120f, defaults.lockClockHeightDp, 0.01f)
        assertEquals(24f + 72f, defaults.lockBottomInsetDp, 0.1f)
    }

    @Test
    fun computeSafeAreaUsesStatusAndDockForHomeAndClockAndShortcutsForLock() {
        val homeSafe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        assertEquals(0f, homeSafe.left, 0.01f)
        assertEquals(96f, homeSafe.top, 0.01f)
        assertEquals(1080f, homeSafe.right, 0.01f)
        assertEquals(2400f - (defaults.dockBottomMarginDp + defaults.dockHeightDp) * metrics.density, homeSafe.bottom, 0.5f)

        val lockSafe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.LOCK)
        assertEquals((defaults.lockClockTopDp + defaults.lockClockHeightDp) * metrics.density, lockSafe.top, 0.5f)
        assertEquals(2400f - defaults.lockBottomInsetDp * metrics.density, lockSafe.bottom, 0.5f)
    }

    @Test
    fun computeSafeAreaClampsInvertedOrExtremeCalibrationToAtLeast20PercentHeight() {
        val extreme = CalibrationConfig(
            dockHeightDp = 600f,
            dockBottomMarginDp = 600f,
            lockClockTopDp = 700f,
            lockClockHeightDp = 400f,
            lockBottomInsetDp = 500f,
        )
        for (target in ScreenTarget.entries) {
            val rect = WallpaperGeometry.computeSafeArea(metrics, extreme, target)
            assertTrue("Safe area height must be >= 20% screen height", rect.height >= metrics.heightPx * 0.2f - 0.5f)
            assertTrue("top must stay within screen", rect.top >= 0f && rect.bottom <= metrics.heightPx.toFloat())
        }
    }

    @Test
    fun fillScreenCoversFullCanvasAndClampsPanToImageEdges() {
        val src = SizeF(4000f, 3000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        val baseRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, TransformState())
        assertEquals(2400f, baseRect.height, 0.5f)
        assertEquals(3200f, baseRect.width, 0.5f)
        assertEquals(-1060f, baseRect.left, 0.5f)

        val clamped = WallpaperGeometry.applyGesture(
            current = TransformState(scale = 1f, offsetX = 0f, offsetY = 0f),
            zoomDelta = 0.5f, // below 1f must clamp to 1f
            panDeltaX = 5000f,
            panDeltaY = -5000f,
            source = src,
            metrics = metrics,
            safeArea = safe,
            mode = FramingMode.FILL_SCREEN,
        )
        assertEquals(1f, clamped.scale, 0.001f)
        val drawRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, clamped)
        assertTrue(drawRect.left <= 0.01f && drawRect.right >= 1079.99f)
        assertTrue(drawRect.top <= 0.01f && drawRect.bottom >= 2399.99f)
    }

    @Test
    fun fitSafeAreaCentersLandscapeImageInsideSafeRect() {
        val src = SizeF(2000f, 1000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        val drawRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FIT_SAFE_AREA, TransformState())
        assertEquals(1080f, drawRect.width, 0.5f)
        assertEquals(540f, drawRect.height, 0.5f)
        assertEquals(safe.centerY, drawRect.centerY, 0.5f)
        assertTrue(drawRect.top >= safe.top && drawRect.bottom <= safe.bottom)
    }

    @Test
    fun extremePanoramaTinyAndZeroSourceDimensionsNeverProduceNaN() {
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        for (src in listOf(SizeF(6000f, 800f), SizeF(64f, 64f), SizeF(0f, 0f))) {
            for (mode in FramingMode.entries) {
                val rect = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, TransformState(scale = 2f, offsetX = 9999f, offsetY = -9999f))
                assertTrue(rect.left.isFinite() && rect.top.isFinite() && rect.right.isFinite() && rect.bottom.isFinite())
            }
        }
    }
}
```

- [ ] **Step 3: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.geometry.WallpaperGeometryTest"`
Expected: FAIL with unresolved reference `WallpaperGeometry`.

- [ ] **Step 4: Implement `WallpaperGeometry.kt`**

Create `app/src/main/java/com/lukaop/walldroid/geometry/WallpaperGeometry.kt` implementing all types and functions in `Interfaces`:
- `defaultsFor`: `dockHeightDp = 96f`, `dockBottomMarginDp = navBarDp + 16f`, `lockClockTopDp = statusBarDp + 56f`, `lockClockHeightDp = 120f`, `lockBottomInsetDp = navBarDp + 72f` (using safe `density.coerceAtLeast(0.5f)`).
- `computeSafeArea`: compute `rawTop` and `rawBottom` per spec (`HOME`: `statusBarPx` to `heightPx - (dockBottomMarginDp + dockHeightDp)*density`; `LOCK`: `(lockClockTopDp + lockClockHeightDp)*density` to `heightPx - lockBottomInsetDp*density`); enforce `minHeight = heightPx * 0.2f`; if `rawBottom - rawTop < minHeight`, center a `minHeight` band inside `[0, heightPx]` anchored around `((rawTop + rawBottom) / 2f).coerceIn(minHeight / 2f, heightPx - minHeight / 2f)`.
- `computeBaseScale`: guard `source.width <= 0f || source.height <= 0f || metrics.widthPx <= 0 || metrics.heightPx <= 0` returning `1f`; `FILL_SCREEN` -> `max(targetW/srcW, targetH/srcH)`, `FIT_SCREEN` -> `min(targetW/srcW, targetH/srcH)`, `FIT_SAFE_AREA` -> `min(safeW/srcW, safeH/srcH)`.
- `clampTransform`: `FILL_SCREEN` clamps `scale` in `[1f, 5f]` and `offsetX/Y` to `±max(0f, (drawnW - targetW) / 2f)` / `±max(0f, (drawnH - targetH) / 2f)`. `FIT_SCREEN` and `FIT_SAFE_AREA` clamp `scale` in `[0.5f, 5f]` and keep at least `25%` of the drawn image (or 64px) overlapping the screen rect so the user can never lose the image off-screen.
- `computeDrawRect`: apply `clampTransform`, compute `drawnW = srcW * baseScale * clamped.scale`, `drawnH = srcH * baseScale * clamped.scale`, centered on `refRect` (`safeArea` for `FIT_SAFE_AREA`, full screen for `FILL_SCREEN`/`FIT_SCREEN`) plus `(clamped.offsetX, clamped.offsetY)`.

- [ ] **Step 5: Run tests to verify pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.geometry.WallpaperGeometryTest"`
Expected: PASS (all 6 tests green).

- [ ] **Step 6: Commit**

```bash
git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradle/ gradlew gradlew.bat app/
git commit -m "feat: scaffold Android project and pure-Kotlin WallpaperGeometry engine"
```

---

### Task 2: Pure-Kotlin Pixel Effects (`StackBlur`, Dominant Color, Sample Sizing)

**Files:**
- Create: `app/src/main/java/com/lukaop/walldroid/imaging/PixelEffects.kt`
- Test: `app/src/test/java/com/lukaop/walldroid/imaging/PixelEffectsTest.kt`

**Interfaces:**
- Consumes: none
- Produces (in `com.lukaop.walldroid.imaging`):
  - `object PixelEffects`:
    - `fun stackBlurArgb(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray`
    - `fun extractDominantColor(pixels: IntArray): Int`
    - `fun computeInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int`
    - `fun computeScaledDimensions(srcWidth: Int, srcHeight: Int, maxEdge: Int): Pair<Int, Int>`

- [ ] **Step 1: Write failing JVM tests for `PixelEffects`**

Create `app/src/test/java/com/lukaop/walldroid/imaging/PixelEffectsTest.kt`:

```kotlin
package com.lukaop.walldroid.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelEffectsTest {

    @Test
    fun stackBlurSoftensSharpEdgeAndPreservesOpaqueAlpha() {
        val w = 20
        val h = 10
        val pixels = IntArray(w * h) { i ->
            if (i % w < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt()
        }
        val blurred = PixelEffects.stackBlurArgb(pixels, w, h, radius = 4)
        assertEquals(pixels.size, blurred.size)
        val boundaryPixel = blurred[5 * w + 10]
        val alpha = (boundaryPixel ushr 24) and 0xFF
        val red = (boundaryPixel ushr 16) and 0xFF
        val blue = boundaryPixel and 0xFF
        assertEquals(0xFF, alpha)
        assertTrue("Expected mixed red channel at boundary, got $red", red in 40..215)
        assertTrue("Expected mixed blue channel at boundary, got $blue", blue in 40..215)
    }

    @Test
    fun stackBlurHandlesDegenerateInputsWithoutThrowing() {
        assertEquals(0, PixelEffects.stackBlurArgb(IntArray(0), 0, 0, 5).size)
        val single = intArrayOf(0xFF123456.toInt())
        assertEquals(0xFF123456.toInt(), PixelEffects.stackBlurArgb(single, 1, 1, 10)[0])
        assertEquals(0xFF123456.toInt(), PixelEffects.stackBlurArgb(single, 1, 1, 0)[0])
        val small = IntArray(4) { 0xFF112233.toInt() }
        val hugeRadius = PixelEffects.stackBlurArgb(small, 2, 2, radius = 50)
        assertEquals(0xFF112233.toInt(), hugeRadius[0])
    }

    @Test
    fun extractDominantColorFindsMajorityBucketAndHandlesEmptyInput() {
        val pixels = IntArray(100) { i -> if (i < 75) 0xFF2266AA.toInt() else 0xFFEEEEEE.toInt() }
        val dominant = PixelEffects.extractDominantColor(pixels)
        assertEquals(0xFF, (dominant ushr 24) and 0xFF)
        val r = (dominant ushr 16) and 0xFF
        val g = (dominant ushr 8) and 0xFF
        val b = dominant and 0xFF
        assertTrue("Expected blueish dominant color, got ($r,$g,$b)", b > g && g > r)

        val fallback = PixelEffects.extractDominantColor(IntArray(0))
        assertEquals(0xFF, (fallback ushr 24) and 0xFF)
    }

    @Test
    fun computeInSampleSizeReturnsPowerOfTwoAndGuardsZeroInputs() {
        assertEquals(1, PixelEffects.computeInSampleSize(1080, 2400, 1080, 2400))
        assertEquals(2, PixelEffects.computeInSampleSize(4000, 3000, 1080, 1080))
        assertEquals(4, PixelEffects.computeInSampleSize(8000, 6000, 1080, 1080))
        assertEquals(1, PixelEffects.computeInSampleSize(0, 0, 1080, 2400))
        assertEquals(1, PixelEffects.computeInSampleSize(4000, 3000, 0, 0))
    }

    @Test
    fun computeScaledDimensionsCapsLongEdgePreservingAspectRatio() {
        assertEquals(200 to 100, PixelEffects.computeScaledDimensions(4000, 2000, maxEdge = 200))
        assertEquals(100 to 200, PixelEffects.computeScaledDimensions(1000, 2000, maxEdge = 200))
        assertEquals(64 to 64, PixelEffects.computeScaledDimensions(64, 64, maxEdge = 200))
        assertEquals(1 to 1, PixelEffects.computeScaledDimensions(0, 0, maxEdge = 200))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.imaging.PixelEffectsTest"`
Expected: FAIL with unresolved reference `PixelEffects`.

- [ ] **Step 3: Implement `PixelEffects.kt`**

Create `app/src/main/java/com/lukaop/walldroid/imaging/PixelEffects.kt`:
- `stackBlurArgb`: return a copy immediately if `pixels.isEmpty() || width <= 0 || height <= 0 || pixels.size < width * height || radius <= 0`. Clamp `r = radius.coerceIn(1, 40)`. Run a 2-pass (horizontal + vertical) separable box blur repeated 2 times (gives smooth Gaussian-like blur in ~35 lines, zero OOB risk when `r > width` by clamping edge indices `0..(dim-1)`), always setting alpha to `0xFF`.
- `extractDominantColor`: on empty input return `0xFF1A1A1E.toInt()`. Otherwise quantize each pixel's RGB into 4-bit buckets (`r ushr 4`, `g ushr 4`, `b ushr 4`), track bucket counts and RGB sums, pick the highest-count bucket (slightly preferring non-near-pure-black/white only if tied), and return opaque ARGB mean of that bucket.
- `computeInSampleSize`: standard Android power-of-2 loop guarded so result is always `>= 1` even on `<= 0` inputs.
- `computeScaledDimensions`: return `1 to 1` if `srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0`; if `max(srcWidth, srcHeight) <= maxEdge` return `srcWidth to srcHeight`; otherwise scale proportionally rounding to `>= 1`.

- [ ] **Step 4: Run tests to verify pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.imaging.PixelEffectsTest"`
Expected: PASS (all 5 tests green).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/lukaop/walldroid/imaging/PixelEffects.kt app/src/test/java/com/lukaop/walldroid/imaging/PixelEffectsTest.kt
git commit -m "feat: add pure-Kotlin PixelEffects for blur, dominant color, and sampling"
```

---

### Task 3: Android Image Codec, Offscreen Wallpaper Renderer & Output Adapters

**Files:**
- Create: `app/src/main/java/com/lukaop/walldroid/imaging/ImageCodec.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/imaging/WallpaperRenderer.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/imaging/WallpaperOutput.kt`
- Test: `app/src/test/java/com/lukaop/walldroid/imaging/WallpaperOutputTest.kt`

**Interfaces:**
- Consumes:
  - `WallpaperGeometry.computeDrawRect`, `DeviceMetrics`, `RectBounds`, `FramingMode`, `TransformState`, `SizeF`, `ScreenTarget` (Task 1)
  - `PixelEffects.{stackBlurArgb, extractDominantColor, computeInSampleSize, computeScaledDimensions}` (Task 2)
- Produces (in `com.lukaop.walldroid.imaging`):
  - `sealed interface BackgroundStyle { data class Blur(val intensity: Float = 0.5f) : BackgroundStyle; data class Solid(val argbColor: Int) : BackgroundStyle }`
  - `data class DecodedPreview(val bitmap: Bitmap?, val sourceWidth: Int, val sourceHeight: Int, val dominantColor: Int, val blurBaseBitmap: Bitmap?)`
  - `interface ImageCodec`:
    - `suspend fun decodePreview(uriString: String, maxEdgePx: Int): Result<DecodedPreview>`
    - `suspend fun decodeForRender(uriString: String, reqWidth: Int, reqHeight: Int): Result<Bitmap>`
    - `fun createBlurredBitmap(blurBase: Bitmap, intensity: Float): Bitmap`
    - `suspend fun saveOverlayScreenshot(target: ScreenTarget, uriString: String, maxEdgePx: Int): Result<String>`
    - `fun loadOverlayBitmap(filePath: String): Bitmap?`
    - `fun deleteOverlayScreenshot(filePath: String)`
  - `class AndroidImageCodec(private val context: Context) : ImageCodec`
  - `enum class ApplyScope { HOME, LOCK, BOTH }`
  - `data class RenderRequest(val uriString: String, val sourceSize: SizeF, val metrics: DeviceMetrics, val safeArea: RectBounds, val mode: FramingMode, val transform: TransformState, val background: BackgroundStyle, val blurBase: Bitmap?)`
  - `interface WallpaperOutput`:
    - `suspend fun applySingle(request: RenderRequest, scope: ApplyScope): Result<Unit>`
    - `suspend fun applySeparate(homeRequest: RenderRequest, lockRequest: RenderRequest): Result<Unit>`
    - `suspend fun saveToMediaStore(request: RenderRequest, target: ScreenTarget): Result<String>`
    - `suspend fun writeToStream(request: RenderRequest, outputStream: OutputStream): Result<Unit>`
  - `class AndroidWallpaperOutput(private val context: Context, private val codec: ImageCodec, private val renderer: WallpaperRenderer) : WallpaperOutput`
  - `object ExportNaming`:
    - `fun buildExportFileName(target: ScreenTarget, epochMillis: Long): String`
    - `fun wallpaperFlagsFor(scope: ApplyScope): Int`
    - `fun exifOrientationToDegrees(exifOrientation: Int): Int`
    - `fun computeDecodeTargetSize(drawRect: RectBounds, metrics: DeviceMetrics): Pair<Int, Int>`

- [ ] **Step 1: Write failing JVM tests for `ExportNaming`**

Create `app/src/test/java/com/lukaop/walldroid/imaging/WallpaperOutputTest.kt`:

```kotlin
package com.lukaop.walldroid.imaging

import android.app.WallpaperManager
import androidx.exifinterface.media.ExifInterface
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperOutputTest {

    @Test
    fun buildExportFileNameIncludesTargetAndPngExtension() {
        val homeName = ExportNaming.buildExportFileName(ScreenTarget.HOME, epochMillis = 1_765_060_800_000L)
        val lockName = ExportNaming.buildExportFileName(ScreenTarget.LOCK, epochMillis = 1_765_060_800_000L)
        assertTrue(homeName.startsWith("Walldroid_home_") && homeName.endsWith(".png"))
        assertTrue(lockName.startsWith("Walldroid_lock_") && lockName.endsWith(".png"))
    }

    @Test
    fun wallpaperFlagsMapApplyScopesExactly() {
        assertEquals(WallpaperManager.FLAG_SYSTEM, ExportNaming.wallpaperFlagsFor(ApplyScope.HOME))
        assertEquals(WallpaperManager.FLAG_LOCK, ExportNaming.wallpaperFlagsFor(ApplyScope.LOCK))
        assertEquals(
            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
            ExportNaming.wallpaperFlagsFor(ApplyScope.BOTH),
        )
    }

    @Test
    fun exifOrientationMapsToClockwiseDegrees() {
        assertEquals(0, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_NORMAL))
        assertEquals(90, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(180, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(270, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_270))
    }

    @Test
    fun computeDecodeTargetSizeCapsMemoryWhilePreservingZoomDetail() {
        val metrics = DeviceMetrics(1080, 2400, 420, 2.625f, 96, 63)
        val zoomed = ExportNaming.computeDecodeTargetSize(RectBounds(-1000f, -1000f, 3000f, 5000f), metrics)
        assertTrue(zoomed.first in 1080..4096 && zoomed.second in 2400..4096)
        val fitted = ExportNaming.computeDecodeTargetSize(RectBounds(0f, 500f, 1080f, 1100f), metrics)
        assertEquals(1080 to 600, fitted)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.imaging.WallpaperOutputTest"`
Expected: FAIL with unresolved references `ExportNaming` / `ApplyScope`.

- [ ] **Step 3: Implement `ImageCodec.kt`, `WallpaperRenderer.kt`, and `WallpaperOutput.kt`**

- `ImageCodec.kt`:
  - `AndroidImageCodec`: read bounds first (`inJustDecodeBounds = true`) + EXIF orientation (`ExifInterface`, accounting for 90°/270° width/height swap to report true upright `sourceWidth`/`sourceHeight`). On API 28+, decode via `ImageDecoder.createSource(contentResolver, uri)` with `setTargetSampleSize` (automatically applies EXIF) and `ALLOCATOR_SOFTWARE` for pixel access; on API 26–27, decode via `BitmapFactory` + `inSampleSize` and rotate via `Matrix` using `ExportNaming.exifOrientationToDegrees`. Catch `SecurityException`, `IOException`, `OutOfMemoryError`, and `IllegalArgumentException` returning `Result.failure(...)`.
  - Generate `blurBaseBitmap` scaled to `maxEdge = 200` (`PixelEffects.computeScaledDimensions`) and extract `dominantColor` from `blurBaseBitmap` pixels.
  - `createBlurredBitmap(blurBase, intensity)`: map `intensity` (`0.1f..1.0f`) to radius `3..24`, run `PixelEffects.stackBlurArgb`, return new `ARGB_8888` `Bitmap`.
  - `saveOverlayScreenshot`: decode screenshot capped at `maxEdgePx`, compress JPEG quality 85 into `File(context.filesDir, if (target == HOME) "overlay_home.jpg" else "overlay_lock.jpg")`, return absolute path.
- `WallpaperRenderer.kt`:
  - `WallpaperRenderer(private val codec: ImageCodec)`: `suspend fun render(request: RenderRequest): Result<Bitmap>`: compute `drawRect = WallpaperGeometry.computeDrawRect(request.sourceSize, request.metrics, request.safeArea, request.mode, request.transform)`, decode source using `ExportNaming.computeDecodeTargetSize(drawRect, request.metrics)`, allocate `Bitmap.createBitmap(metrics.widthPx, metrics.heightPx, ARGB_8888)`, draw background (`Solid` fill or `Blur` bitmap scaled cover-filling full screen with `FILTER_BITMAP_FLAG`), draw source bitmap into `RectF(drawRect.left, drawRect.top, drawRect.right, drawRect.bottom)` with `Paint(ANTI_ALIAS_FLAG or FILTER_BITMAP_FLAG)`, recycle temporary bitmaps, return output `Bitmap`.
- `WallpaperOutput.kt`:
  - `ExportNaming` implementing the 4 tested helpers (`buildExportFileName` using UTC `SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)`, `wallpaperFlagsFor`, `exifOrientationToDegrees`, `computeDecodeTargetSize` capping decoded edge at `max(metrics.widthPx, metrics.heightPx).coerceAtMost(4096)` up to `4096`).
  - `AndroidWallpaperOutput`: `applySingle` and `applySeparate` render offscreen, call `wallpaperManager.suggestDesiredDimensions(metrics.widthPx, metrics.heightPx)`, call `wallpaperManager.setBitmap(bitmap, null, true, flags)`, recycle bitmap in `finally`, return `Result`. `saveToMediaStore` writes PNG (`quality = 100`) to `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` with `RELATIVE_PATH = Environment.DIRECTORY_PICTURES + "/Walldroid"` (API 29+); `writeToStream` compresses PNG to any `OutputStream` (used by API 26–28 `CreateDocument`).

- [ ] **Step 4: Run tests to verify pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.imaging.WallpaperOutputTest"`
Expected: PASS (all 4 tests green).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/lukaop/walldroid/imaging/ app/src/test/java/com/lukaop/walldroid/imaging/WallpaperOutputTest.kt
git commit -m "feat: implement image codec, offscreen wallpaper renderer, and output adapters"
```

---

### Task 4: Calibration Persistence, Intent Parser & Editor ViewModel State Machine

**Files:**
- Create: `app/src/main/java/com/lukaop/walldroid/data/CalibrationStore.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/editor/EditorState.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/editor/IntentParser.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/editor/EditorViewModel.kt`
- Test: `app/src/test/java/com/lukaop/walldroid/editor/IntentParserTest.kt`
- Test: `app/src/test/java/com/lukaop/walldroid/editor/EditorViewModelTest.kt`

**Interfaces:**
- Consumes:
  - `WallpaperGeometry`, `DeviceMetrics`, `CalibrationConfig`, `ScreenTarget`, `FramingMode`, `TransformState`, `SizeF`, `RectBounds` (Task 1)
  - `ImageCodec`, `DecodedPreview`, `BackgroundStyle`, `WallpaperOutput`, `ApplyScope`, `RenderRequest` (Task 3)
- Produces:
  - `com.lukaop.walldroid.data`: `PersistedCalibration`, `CalibrationStorage`, `SharedPreferencesCalibrationStore(context)`
  - `com.lukaop.walldroid.editor`:
    - `enum class OverlayMode { SIMULATED, SCREENSHOT, HIDDEN }`
    - `data class EditorSlotState(val uriString: String? = null, val previewBitmap: Bitmap? = null, val blurBaseBitmap: Bitmap? = null, val blurredBackgroundBitmap: Bitmap? = null, val sourceSize: SizeF? = null, val dominantColor: Int = 0xFF1A1A1E.toInt(), val mode: FramingMode = FramingMode.FILL_SCREEN, val transform: TransformState = TransformState(), val background: BackgroundStyle = BackgroundStyle.Blur(0.5f))`
    - `data class EditorUiState(val metrics: DeviceMetrics, val calibration: PersistedCalibration, val activeTab: ScreenTarget = ScreenTarget.HOME, val isLinked: Boolean = true, val overlayMode: OverlayMode = OverlayMode.SIMULATED, val homeSlot: EditorSlotState = EditorSlotState(), val lockSlot: EditorSlotState = EditorSlotState(), val homeScreenshotBitmap: Bitmap? = null, val lockScreenshotBitmap: Bitmap? = null, val isBusy: Boolean = false, val launchedFromAttachData: Boolean = false, val attachResultReady: Boolean = false, val snackbarMessage: UiMessage? = null)` (with computed `displayedSlot`, `effectiveSafeArea`, `showLinkedLockHint`: true when `isLinked && activeTab == LOCK && displayedSlot.mode == FIT_SAFE_AREA && displayedSlot.uriString != null`)
    - `sealed interface UiMessage` (string-resource enum/sealed keys so `EditorViewModel` stays Android-Context-free and tests assert exact error/success keys!)
    - `sealed interface ExternalEntry { data class LoadImage(val uriString: String, val fromAttachData: Boolean) : ExternalEntry; data object OpenEmpty : ExternalEntry }`
    - `object IntentParser { fun parse(action: String?, type: String?, dataUri: String?, streamUri: String?): ExternalEntry }`
    - `class EditorViewModel(calibrationStorage: CalibrationStorage, imageCodec: ImageCodec, wallpaperOutput: WallpaperOutput, ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : ViewModel()` exposing `val uiState: StateFlow<EditorUiState>` and methods: `updateDeviceMetrics(metrics)`, `handleExternalEntry(entry)`, `selectTab(target)`, `toggleLinked()`, `cycleOverlayMode()`, `loadImage(uriString, fromAttachData = false)`, `setFramingMode(mode)`, `onGestureTransform(zoomDelta, panDeltaX, panDeltaY)`, `onDoubleTapReset()`, `setBackgroundStyle(style)`, `updateCalibration(transform: (CalibrationConfig) -> CalibrationConfig)`, `resetCalibration()`, `importOverlayScreenshot(target, uriString)`, `removeOverlayScreenshot(target)`, `setOverlayOpacity(target, opacity)`, `applyWallpaper(scope)`, `saveActiveToMediaStore()`, `saveActiveToStream(outputStream)`, `consumeSnackbar()`, `consumeAttachResult()`.

- [ ] **Step 1: Write failing JVM tests for `IntentParser` and `EditorViewModel`**

Create `app/src/test/java/com/lukaop/walldroid/editor/IntentParserTest.kt` asserting:
- `ACTION_SEND` + `image/jpeg` + `streamUri` -> `ExternalEntry.LoadImage(uri, fromAttachData = false)`
- `ACTION_ATTACH_DATA` + `image/png` + `dataUri` -> `ExternalEntry.LoadImage(uri, fromAttachData = true)`
- `ACTION_SET_WALLPAPER` / `ACTION_MAIN` / non-image type / null URI -> `ExternalEntry.OpenEmpty`

Create `app/src/test/java/com/lukaop/walldroid/editor/EditorViewModelTest.kt` using tiny in-memory `FakeCalibrationStorage`, `FakeImageCodec` (supports returning success with custom `sourceWidth`/`sourceHeight` or failure with `SecurityException`), and `FakeWallpaperOutput` (records `appliedRequests` + `savedTargets`), asserting:
1. `linkedFitSafeAreaAlwaysUsesHomeSafeAreaForLockPreviewAndApply`: load image in Linked mode, set `FIT_SAFE_AREA`, switch to `LOCK` tab -> `uiState.effectiveSafeArea == homeSafeArea`, `uiState.showLinkedLockHint == true`, and `applyWallpaper(ApplyScope.LOCK)` + `applyWallpaper(ApplyScope.BOTH)` both receive `homeSafeArea`.
2. `unlinkInFitSafeAreaRefitsLockToLockSafeAreaWhileKeepingHome`: zoom/pan Home in `FIT_SAFE_AREA`, call `toggleLinked()` -> `isLinked == false`, `homeSlot` keeps its transform, `lockSlot` resets to `TransformState(1f, 0f, 0f)` and uses `lockSafeArea` when `LOCK` tab is active.
3. `unlinkInFillScreenPreservesVisualCropAndRelinkCopiesActiveTab`: zoom/pan in `FILL_SCREEN`, `toggleLinked()` -> `lockSlot.transform == homeSlot.transform`; load second image on `LOCK`, then `toggleLinked()` back to Linked -> shared `homeSlot` adopts `LOCK`'s image & transform.
4. `externalImageInIndependentModeReplacesOnlyActiveTab`: in Independent mode with Home="uri://home" and Lock="uri://lock", switch to `LOCK`, handle `ExternalEntry.LoadImage("uri://new", fromAttachData = true)` -> `homeSlot.uriString == "uri://home"`, `lockSlot.uriString == "uri://new"`, `launchedFromAttachData == true`; applying sets `attachResultReady == true`.
5. `revokedUriSecurityExceptionPreservesExistingStateAndSetsErrorMessage`: load valid image first, then trigger failing `SecurityException` load -> previous valid `uriString` remains intact and `snackbarMessage == UiMessage.IMAGE_LOAD_ERROR`.
6. `calibrationUpdatesAndResetPersistThroughStorage`: update `dockHeightDp` to `120f`, verify saved to `FakeCalibrationStorage`; call `resetCalibration()`, verify defaults restored and screenshot paths cleared.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.editor.*"`
Expected: FAIL with unresolved references.

- [ ] **Step 3: Implement `CalibrationStore.kt`, `EditorState.kt`, `IntentParser.kt`, and `EditorViewModel.kt`**

- `CalibrationStore.kt`: `SharedPreferencesCalibrationStore` reads/writes `dockHeightDp`, `dockBottomMarginDp`, `lockClockTopDp`, `lockClockHeightDp`, `lockBottomInsetDp`, `homeOverlayOpacity`, `lockOverlayOpacity`, `homeScreenshotPath`, `lockScreenshotPath` under prefs name `"walldroid_calibration"`; `reset` clears prefs and returns `PersistedCalibration(CalibrationConfig.defaultsFor(metrics))`.
- `IntentParser.kt`: parse `ACTION_SEND` (requires `type?.startsWith("image/") == true` and non-blank `streamUri`), `ACTION_ATTACH_DATA` (requires non-blank `dataUri` and `type == null || type.startsWith("image/")`), otherwise `OpenEmpty`.
- `EditorViewModel.kt`:
  - Expose `val uiState: StateFlow<EditorUiState>`.
  - Implement all transitions listed in `Interfaces` running `imageCodec` and `wallpaperOutput` on `ioDispatcher`.
  - When `isLinked == true`, `homeSlot` holds the single shared state; `displayedSlot` returns `homeSlot`, and `effectiveSafeArea` returns `WallpaperGeometry.computeSafeArea(metrics, calibration.config, ScreenTarget.HOME)`.
  - When `isLinked == false`, `displayedSlot` returns `homeSlot` or `lockSlot` per `activeTab`, and `effectiveSafeArea` uses `activeTab`.
  - On image load and whenever `setBackgroundStyle(BackgroundStyle.Blur(intensity))` updates blur intensity, regenerate `blurredBackgroundBitmap` from `blurBaseBitmap?.let { imageCodec.createBlurredBitmap(it, intensity) }` on `ioDispatcher` so preview and export stay identical.
  - `applyWallpaper(ApplyScope.BOTH)`: if `isLinked`, call `wallpaperOutput.applySingle(homeRequest, ApplyScope.BOTH)`; if independent and both slots have images, call `wallpaperOutput.applySeparate(homeRequest, lockRequest)` (if one slot has no image, show `UiMessage.MISSING_IMAGE_FOR_OTHER_SCREEN`).
  - `importOverlayScreenshot(target, uriString)`: saves copy via `imageCodec.saveOverlayScreenshot`, deletes previous file if replaced, persists path in `CalibrationStorage`, loads bitmap, and switches `overlayMode = OverlayMode.SCREENSHOT` for instant feedback.

- [ ] **Step 4: Run tests to verify pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.lukaop.walldroid.editor.*"`
Expected: PASS (all `IntentParserTest` + `EditorViewModelTest` tests green).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/lukaop/walldroid/data/ app/src/main/java/com/lukaop/walldroid/editor/ app/src/test/java/com/lukaop/walldroid/editor/
git commit -m "feat: add calibration store, intent parser, and EditorViewModel state machine"
```

---

### Task 5: 1:1 Interactive Wallpaper Canvas & Preview Overlay Layers

**Files:**
- Create: `app/src/main/java/com/lukaop/walldroid/ui/theme/Theme.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/ui/canvas/WallpaperCanvas.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/ui/canvas/PreviewOverlay.kt`

**Interfaces:**
- Consumes:
  - `WallpaperGeometry.computeDrawRect`, `DeviceMetrics`, `CalibrationConfig`, `RectBounds`, `ScreenTarget`, `FramingMode`, `TransformState`, `SizeF` (Task 1)
  - `BackgroundStyle` (Task 3)
  - `EditorSlotState`, `OverlayMode` (Task 4)
- Produces (in `com.lukaop.walldroid.ui`):
  - `WalldroidTheme(content: @Composable () -> Unit)`
  - `WallpaperCanvas(slot: EditorSlotState, metrics: DeviceMetrics, safeArea: RectBounds, onTransformGesture: (zoomDelta: Float, panX: Float, panY: Float) -> Unit, onDoubleTap: () -> Unit, onSingleTap: () -> Unit, onGestureActiveChanged: (Boolean) -> Unit, modifier: Modifier = Modifier)`
  - `PreviewOverlay(metrics: DeviceMetrics, calibration: CalibrationConfig, activeTab: ScreenTarget, overlayMode: OverlayMode, framingMode: FramingMode, safeArea: RectBounds, screenshotBitmap: Bitmap?, screenshotOpacity: Float, isGesturing: Boolean, isCalibrating: Boolean, modifier: Modifier = Modifier)`

- [ ] **Step 1: Implement `Theme.kt`**

Create `app/src/main/java/com/lukaop/walldroid/ui/theme/Theme.kt` with a clean dark-first Material 3 `darkColorScheme` (deep charcoal surface `#101114`, neutral-tinted surface containers, clean high-contrast accents) so wallpapers pop without color distraction.

- [ ] **Step 2: Implement `WallpaperCanvas.kt`**

Create `app/src/main/java/com/lukaop/walldroid/ui/canvas/WallpaperCanvas.kt`:
- Fullscreen Compose `Canvas` (`Modifier.fillMaxSize()`).
- Map target pixel coordinates (`metrics.widthPx × metrics.heightPx`) linearly into Compose canvas size (`scaleX = size.width / metrics.widthPx`, `scaleY = size.height / metrics.heightPx` — 1:1 on edge-to-edge full screen, and automatically proportional if window size differs slightly).
- Layer 1 (Background): draw `Solid(argbColor)` rectangle across full canvas, OR draw `slot.blurredBackgroundBitmap` cover-filling full canvas with bilinear filtering (`FilterQuality.Low`/`Medium`).
- Layer 2 (Wallpaper image): compute `drawRect = WallpaperGeometry.computeDrawRect(slot.sourceSize, metrics, safeArea, slot.mode, slot.transform)` and draw `slot.previewBitmap` into the exact scaled `IntOffset`/`IntSize` (or `drawIntoCanvas` with `RectF`) so preview matches `WallpaperRenderer` pixel-for-pixel.
- Gestures: combine `detectTapGestures(onTap = { onSingleTap() }, onDoubleTap = { onDoubleTap() })` with a custom `awaitEachGesture` pinch+pan detector that invokes `onGestureActiveChanged(true)` on pointer down/drag, converts screen pan delta to target pixel delta, calls `onTransformGesture(zoom, panX, panY)`, and invokes `onGestureActiveChanged(false)` when all pointers lift/cancel.

- [ ] **Step 3: Implement `PreviewOverlay.kt`**

Create `app/src/main/java/com/lukaop/walldroid/ui/canvas/PreviewOverlay.kt`:
- Pure display composable (`pointerInput`-free so all touches pass straight through to `WallpaperCanvas`), rendering nothing when `overlayMode == OverlayMode.HIDDEN`.
- `OverlayMode.SIMULATED`:
  - Status bar band at exact `0..metrics.statusBarPx` (subtle dark translucent tint + simulated `9:41` left and battery/signal glyph bars right) + subtle outlines around each rect in `metrics.cutoutRects`.
  - When `activeTab == HOME`: calibrated dock pill (`bottom = heightPx - dockBottomMarginPx`, `height = dockHeightPx`) with 4–5 subtle rounded-square icon placeholders.
  - When `activeTab == LOCK`: calibrated clock/date block (`top = lockClockTopPx`, `height = lockClockHeightPx`) with stylized time/date preview + 2 subtle circular shortcut indicators above `navBarPx`.
  - Draw a subtle dashed safe-area outline around `safeArea` whenever `framingMode == FIT_SAFE_AREA || isGesturing || isCalibrating`.
- `OverlayMode.SCREENSHOT`:
  - If `screenshotBitmap != null`, draw it scaled to full canvas with `alpha = screenshotOpacity.coerceIn(0f, 0.8f)`, plus the dashed `safeArea` outline while `isCalibrating || framingMode == FIT_SAFE_AREA`. If `screenshotBitmap == null`, gracefully fall back to `SIMULATED` guides so the user never sees a blank overlay by mistake.

- [ ] **Step 4: Verify compilation**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/lukaop/walldroid/ui/theme/ app/src/main/java/com/lukaop/walldroid/ui/canvas/
git commit -m "feat: add 1:1 edge-to-edge WallpaperCanvas and Home/Lock PreviewOverlay"
```

---

### Task 6: Floating HUD, Calibration/Background/Apply Sheets, `MainActivity` & End-to-End Verification

**Files:**
- Create: `app/src/main/java/com/lukaop/walldroid/ui/sheets/CalibrationSheet.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/ui/sheets/BackgroundAndApplySheets.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/ui/EditorScreen.kt`
- Create: `app/src/main/java/com/lukaop/walldroid/MainActivity.kt`
- Modify: `app/src/main/res/values/strings.xml` (ensure every UI label/Snackbar string in pt-BR is defined)

**Interfaces:**
- Consumes:
  - `DeviceMetrics`, `CalibrationConfig`, `ScreenTarget`, `FramingMode` (Task 1)
  - `BackgroundStyle`, `ApplyScope`, `AndroidImageCodec`, `WallpaperRenderer`, `AndroidWallpaperOutput`, `ExportNaming` (Task 3)
  - `SharedPreferencesCalibrationStore`, `EditorViewModel`, `EditorUiState`, `OverlayMode`, `UiMessage`, `IntentParser`, `ExternalEntry` (Task 4)
  - `WalldroidTheme`, `WallpaperCanvas`, `PreviewOverlay` (Task 5)
- Produces: complete launchable Android app (`com.lukaop.walldroid.MainActivity`).

- [ ] **Step 1: Implement `CalibrationSheet.kt` and `BackgroundAndApplySheets.kt`**

- `CalibrationSheet.kt`: `ModalBottomSheet` with light scrim (`Color.Black.copy(alpha = 0.25f)`) so the user sees live dock/clock/screenshot updates behind the sheet as sliders move:
  - Read-only device summary header: `"${metrics.widthPx} × ${metrics.heightPx} px • ${metrics.densityDpi} dpi • Status ${statusDp} dp • Nav ${navDp} dp"`.
  - Tabs or clean sections for **Tela inicial** (`dockHeightDp` 40..180 dp, `dockBottomMarginDp` 0..140 dp, Importar/Remover print + Opacidade 0–80%) and **Tela de bloqueio** (`lockClockTopDp` 24..260 dp, `lockClockHeightDp` 60..240 dp, `lockBottomInsetDp` 24..180 dp, Importar/Remover print + Opacidade 0–80%).
  - **Restaurar padrões** button calling `onReset()`.
- `BackgroundAndApplySheets.kt`:
  - `BackgroundSheet`: segmented toggle **Desfoque | Cor sólida**; Blur shows intensity slider (`10%–100%`); Solid shows preset swatches (`dominantColor` marked "Auto", `#000000`, `#18181B`, `#27272A`, `#FFFFFF`, `#0F172A`, `#1E293B`).
  - `ApplySheet`: list of 4 clean actions — **Aplicar na Tela Inicial**, **Aplicar na Tela de Bloqueio**, **Aplicar em Ambas**, and **Salvar na Galeria** — showing a compact progress indicator while `isBusy == true`.

- [ ] **Step 2: Implement `EditorScreen.kt`**

Create `app/src/main/java/com/lukaop/walldroid/ui/EditorScreen.kt`:
- Fullscreen `Box` layering: `WallpaperCanvas` -> `PreviewOverlay` -> empty-state centered card when `displayedSlot.uriString == null` (**Escolher imagem** primary button + **Calibrar** secondary button) -> floating HUD (`AnimatedVisibility` / alpha fade to `0.15f` while `isGesturing`, hidden when toggled off by single tap):
  - **Top floating pill** (`statusBarsPadding()` + `8.dp`): segmented **Tela inicial | Bloqueio**, Link/Unlink icon toggle (with content description in pt-BR), Overlay cycle icon button (`Simulado / Print / Oculto`).
  - **Contextual 1-line hint chip** below top pill only when `uiState.showLinkedLockHint`: *"Modo vinculado usa a área útil da Home — toque em Desvincular para enquadrar a tela de bloqueio."* with quick action to call `onToggleLinked()`.
  - **Bottom floating pill** (`navigationBarsPadding()` + `12.dp`): compact icon+label buttons for **Foto**, **Enquadrar** (cycles or opens compact 3-option row: *Tela cheia*, *Encaixar tela*, *Área útil*), **Fundo** (enabled/highlighted in Fit modes, always tappable when image loaded), **Calibrar**, **Aplicar**.
- `SnackbarHost` positioned above bottom pill displaying localized `UiMessage` strings.
- Hosts `CalibrationSheet`, `BackgroundSheet`, and `ApplySheet`.

- [ ] **Step 3: Implement `MainActivity.kt` and complete `strings.xml`**

Create `app/src/main/java/com/lukaop/walldroid/MainActivity.kt`:
- Call `enableEdgeToEdge(SystemBarStyle.dark(TRANSPARENT), SystemBarStyle.dark(TRANSPARENT))` before `setContent`, set `window.attributes.layoutInDisplayCutoutMode` (`ALWAYS` on API 30+, `SHORT_EDGES` on API 28–29).
- Compute `DeviceMetrics` using `WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(this).bounds`, `resources.displayMetrics`, and `ViewCompat.setOnApplyWindowInsetsListener(window.decorView)` reading `statusBars`, `navigationBars`, and `displayCutout.boundingRects`; feed updates to `viewModel.updateDeviceMetrics(...)`.
- Wire `ActivityResultContracts.PickVisualMedia` launchers for wallpaper picking, Home screenshot picking, and Lock screenshot picking.
- Wire `ActivityResultContracts.CreateDocument("image/png")` launcher for API 26–28 gallery save fallback (on API 29+, `viewModel.saveActiveToMediaStore()` runs directly without picker).
- Handle `IntentParser.parse(...)` in `onCreate` (only when `savedInstanceState == null`) and in `onNewIntent(intent)`.
- Observe `uiState.attachResultReady`: call `setResult(Activity.RESULT_OK)` and `viewModel.consumeAttachResult()` (leaving Activity open with Snackbar confirmation per spec).
- Ensure all pt-BR copy in `app/src/main/res/values/strings.xml` is complete and concise.

- [ ] **Step 4: Run full unit test suite, debug APK build, and Android lint**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`
Expected: All unit tests PASS, `app/build/outputs/apk/debug/app-debug.apk` builds cleanly with exit code 0, and lint reports 0 errors.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/lukaop/walldroid/ui/ app/src/main/java/com/lukaop/walldroid/MainActivity.kt app/src/main/res/values/strings.xml
git commit -m "feat: wire edge-to-edge HUD, calibration/background/apply sheets, and MainActivity"
```
