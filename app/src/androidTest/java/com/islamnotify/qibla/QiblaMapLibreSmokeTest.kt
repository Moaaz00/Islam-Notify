package com.islamnotify.qibla

import android.graphics.Bitmap
import android.os.Environment
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.data.map.QiblaMapLens
import com.islamnotify.qibla.data.map.QiblaMapStyleHelper
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.presentation.ManualMapLoadState
import com.islamnotify.qibla.presentation.ManualMapStage
import com.islamnotify.qibla.presentation.QiblaScreen
import com.islamnotify.qibla.presentation.QiblaUiState
import com.islamnotify.ui.theme.IslamNotifyTheme
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * Real MapLibre rendering smoke test anchored strictly on a public landmark (Tahrir Square, Cairo).
 * Never reads or writes user location, permissions, or persisted app data.
 */
@RunWith(AndroidJUnit4::class)
class QiblaMapLibreSmokeTest {

    @get:Rule
    val rule = createComposeRule()

    // Public landmark only (Tahrir Square, Cairo)
    private val publicOrigin = GeoPoint(30.0444, 31.2357)
    private val publicBearing = QiblaCalculator.calculate(publicOrigin)

    @Test
    fun renderPublicArea_exploreAndAlignAndLocked_logsLayerIdsAndCounts() {
        val styleLoaded = CountDownLatch(1)
        val mapFinished = CountDownLatch(1)
        var loadedStyleRef: Style? = null
        var mapRef: MapLibreMap? = null

        var uiState by mutableStateOf(
            QiblaUiState(
                mode = QiblaMode.MANUAL_MAP,
                hasMagnetometer = true,
                locationState = QiblaLocationState(
                    selectedLocation = publicOrigin,
                    isLocationManuallyPinned = true,
                ),
                bearingResult = publicBearing,
                manualMapStage = ManualMapStage.EXPLORE,
                manualMapZoom = QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM,
                manualMapLoadState = ManualMapLoadState.LOADING,
            ),
        )

        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IslamNotifyTheme {
                    QiblaScreen(
                        uiState = uiState,
                        manualMapContent = { target, zoom, bearingDeg, token, scroll, zoomEnabled, gpsFix, savedPin, sessionOverride, landmark, onIdle, onLandmarkClick, modifier ->
                            QiblaMapLens(
                                cameraTarget = target,
                                shape = RoundedCornerShape(20.dp),
                                zoom = zoom,
                                bearingDegrees = bearingDeg,
                                tiltDegrees = 0.0,
                                enableScroll = scroll,
                                enableZoom = zoomEnabled,
                                enableRotate = false,
                                enableTilt = false,
                                showNativeAttribution = false,
                                driveCameraFromProps = false,
                                cameraMoveToken = token,
                                gpsFix = gpsFix,
                                showGpsDot = false,
                                showManualMarkers = true,
                                applyManualMapStyle = true,
                                savedPinPoint = savedPin,
                                sessionOverridePoint = sessionOverride,
                                landmarkPoint = landmark,
                                onMapReady = { m -> mapRef = m },
                                onStyleLoaded = { s ->
                                    loadedStyleRef = s
                                    val ids = s.layers.filter {
                                        val id = it.id.lowercase()
                                        id.contains("building") || id.contains("house") ||
                                            id.contains("road") || id.contains("highway") || id.contains("poi")
                                    }.joinToString(",") { "${it.id}(${it.javaClass.simpleName})" }
                                    Log.i("QiblaSmoke", "LIBERTY_LAYERS=$ids")
                                    styleLoaded.countDown()
                                },
                                onDidFinishLoadingMap = {
                                    uiState = uiState.copy(manualMapLoadState = ManualMapLoadState.LOADED)
                                    mapFinished.countDown()
                                },
                                onCameraIdle = { pos ->
                                    pos.target?.let {
                                        onIdle(GeoPoint(it.latitude, it.longitude), pos.zoom, pos.bearing)
                                    }
                                },
                                onMapClick = if (onLandmarkClick != null) {
                                    { pt, _ ->
                                        onLandmarkClick(pt)
                                        true
                                    }
                                } else {
                                    null
                                },
                                modifier = modifier.fillMaxSize(),
                            )
                        },
                    )
                }
            }
        }

        assertTrue("Style did not load within 20s", styleLoaded.await(20, TimeUnit.SECONDS))
        mapFinished.await(15, TimeUnit.SECONDS)
        Thread.sleep(2500) // Allow tiles + labels to settle for screenshot

        rule.runOnUiThread {
            val m = mapRef
            val s = loadedStyleRef
            if (m != null && s != null) {
                QiblaMapStyleHelper.logDebugViewportCounts(m, s, isDebugBuild = true)
            }
        }
        rule.waitForIdle()
        takeScreenShot("qibla_smoke_explore.png")

        // Transition to ALIGN at close zoom
        rule.runOnIdle {
            uiState = uiState.copy(
                manualMapStage = ManualMapStage.ALIGN,
                isManualMapAligning = true,
                manualMapAlignedOrigin = publicOrigin,
                manualMapZoom = QiblaMapConfig.MANUAL_MAP_CLOSE_ZOOM,
                manualMapCameraMoveToken = uiState.manualMapCameraMoveToken + 1,
                manualMapLoadState = ManualMapLoadState.LOADED,
            )
        }
        rule.waitForIdle()
        Thread.sleep(3000)
        rule.runOnUiThread {
            val m = mapRef
            val s = loadedStyleRef
            if (m != null && s != null) {
                QiblaMapStyleHelper.logDebugViewportCounts(m, s, isDebugBuild = true)
            }
        }
        rule.waitForIdle()
        takeScreenShot("qibla_smoke_align.png")

        // Transition to Face (Screen 3) illustration
        rule.runOnIdle {
            uiState = uiState.copy(
                manualMapAngleDeg = 90.0,
                manualMapDesiredBearingDeg = 90.0,
                manualMapCameraBearingDeg = 90.0,
                manualMapSettledBearingDeg = 90.0,
                isManualFaceActive = true,
                manualMapCameraMoveToken = uiState.manualMapCameraMoveToken + 1,
            )
        }
        rule.waitForIdle()
        Thread.sleep(1000)
        takeScreenShot("qibla_smoke_face.png")

        // Lock -> Qibla from Cairo (~136°) with H=90° -> ~+46° right
        rule.runOnIdle {
            uiState = uiState.copy(
                manualMapStage = ManualMapStage.LOCKED,
                isManualFaceActive = false,
                manualStep = 2,
                isManualCameraSettled = true,
                manualMapSettledBearingDeg = 90.0,
            )
        }
        rule.waitForIdle()
        Thread.sleep(1500)
        takeScreenShot("qibla_smoke_locked.png")
    }

    private fun takeScreenShot(filename: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val bmp: Bitmap = automation.takeScreenshot() ?: return
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: return
        if (!dir.exists()) dir.mkdirs()
        val out = File(dir, filename)
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        Log.i("QiblaSmoke", "SAVED=$filename (${bmp.width}x${bmp.height})")
    }
}
