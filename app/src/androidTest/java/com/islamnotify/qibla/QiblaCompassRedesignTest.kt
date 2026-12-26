package com.islamnotify.qibla

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.islamnotify.R
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.presentation.LocationPickerDraftMode
import com.islamnotify.qibla.presentation.QiblaScreen
import com.islamnotify.qibla.presentation.QiblaSuggestion
import com.islamnotify.qibla.presentation.QiblaUiState
import com.islamnotify.ui.theme.IslamNotifyTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QiblaCompassRedesignTest {

    @get:Rule
    val rule = createComposeRule()

    private val cairo = GeoPoint(30.0444, 31.2357)
    private val bearing = QiblaCalculator.calculate(cairo) as QiblaBearingResult.Bearing

    private fun str(resId: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(resId, *args)

    private fun baseCompassState(
        health: MagneticHealth = MagneticHealth.CLEAN,
        aligned: Boolean = false,
        tilted: Boolean = false,
        online: Boolean = true,
        pinned: Boolean = false,
        weakGpsMeters: Float = 12f,
        loading: Boolean = false,
    ): QiblaUiState = QiblaUiState(
        mode = QiblaMode.HONEST_COMPASS,
        hasMagnetometer = true,
        hasRealGyroscope = true,
        locationState = QiblaLocationState(
            selectedLocation = cairo,
            isLocationManuallyPinned = pinned,
            gpsFix = LocationFix(cairo, accuracyMeters = weakGpsMeters, provenance = LocationProvenance.LIVE),
        ),
        locationLabel = "Cairo",
        bearingResult = bearing,
        headingDeg = if (aligned) bearing.degreesFromTrueNorth else bearing.degreesFromTrueNorth - 38.0,
        isAligned = aligned,
        isTooTilted = tilted,
        magneticHealth = health,
        isCompassLocationRefreshing = loading,
        compassHeadingLocation = if (loading) null else cairo,
        compassFieldLocation = if (loading) null else cairo,
        compassHeadingHealth = if (loading) MagneticHealth.UNAVAILABLE else health,
        compassFieldHealth = if (loading) MagneticHealth.UNAVAILABLE else health,
        hasFineLocationPermission = true,
        hasMapTilesOrInternet = online,
        suggestion = if (!loading && online && (health == MagneticHealth.CAUTION || health == MagneticHealth.JAMMED)) {
            QiblaSuggestion.SWITCH_TO_MANUAL_MAP
        } else {
            null
        },
    )

    @Test
    fun zeroLayoutJump_acrossAllCompassStates() {
        var currentState by mutableStateOf(baseCompassState(loading = true))
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(uiState = currentState)
            }
        }

        val states = listOf(
            "Loading" to baseCompassState(loading = true),
            "Normal" to baseCompassState(health = MagneticHealth.CLEAN, aligned = false),
            "Aligned" to baseCompassState(health = MagneticHealth.CLEAN, aligned = true),
            "Tilted" to baseCompassState(health = MagneticHealth.CLEAN, tilted = true),
            "Amber Online" to baseCompassState(health = MagneticHealth.CAUTION, online = true),
            "Red Online" to baseCompassState(health = MagneticHealth.JAMMED, online = true),
            "Red Offline" to baseCompassState(health = MagneticHealth.JAMMED, online = false),
            "Normal Again" to baseCompassState(health = MagneticHealth.CLEAN, aligned = false),
        )

        var baselineCardHeightDp: Float? = null
        var baselineDialTopDp: Float? = null
        var baselineDockTopDp: Float? = null

        for ((label, state) in states) {
            rule.runOnIdle { currentState = state }
            rule.waitForIdle()

            val cardBounds = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
            val dialBounds = rule.onNodeWithTag("qibla_compass_dial_stage").getUnclippedBoundsInRoot()
            val dockBounds = rule.onNodeWithTag("qibla_compass_location_capsule").getUnclippedBoundsInRoot()

            val cardHeight = (cardBounds.bottom - cardBounds.top).value
            val dialTop = dialBounds.top.value
            val dockTop = dockBounds.top.value

            if (baselineCardHeightDp == null) {
                baselineCardHeightDp = cardHeight
                baselineDialTopDp = dialTop
                baselineDockTopDp = dockTop
            } else {
                assertTrue(
                    "Guidance card height jumped on $label: expected $baselineCardHeightDp dp, got $cardHeight dp",
                    abs(cardHeight - baselineCardHeightDp) <= 1.0f,
                )
                assertTrue(
                    "Compass dial vertical position jumped on $label: expected $baselineDialTopDp dp, got $dialTop dp",
                    abs(dialTop - baselineDialTopDp!!) <= 1.0f,
                )
                assertTrue(
                    "Bottom dock vertical position jumped on $label: expected $baselineDockTopDp dp, got $dockTop dp",
                    abs(dockTop - baselineDockTopDp!!) <= 1.0f,
                )
            }
        }
    }

    @Test
    fun startupLoading_doesNotFlashEmptyLocationScreen_thenRevealsEmptyWhenComplete() {
        var currentState by mutableStateOf(
            QiblaUiState(
                mode = QiblaMode.HONEST_COMPASS,
                hasMagnetometer = true,
                isInitialLocationLoading = true,
                isCompassLocationRefreshing = true,
            ),
        )
        var chooseClicked = false

        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = currentState,
                    onChangeLocationClick = { chooseClicked = true },
                )
            }
        }

        // While initial location load is in flight, EmptyLocationBody must NEVER flash.
        rule.onNodeWithText(str(R.string.qibla_empty_title)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.qibla_choose_location)).assertDoesNotExist()
        rule.onNodeWithTag("qibla_compass_guidance_card").assertIsDisplayed()
        rule.onNodeWithTag("qibla_compass_dial_stage").assertIsDisplayed()

        // Once initial load completes with no location, EmptyLocationBody renders with original Choose location CTA.
        rule.runOnIdle {
            currentState = currentState.copy(
                isInitialLocationLoading = false,
                isCompassLocationRefreshing = false,
            )
        }
        rule.waitForIdle()

        rule.onNodeWithText(str(R.string.qibla_empty_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_choose_location)).assertIsDisplayed().performClick()
        assertTrue(chooseClicked)
    }

    @Test
    fun copyAndBottomDock_singleIconCapsuleRemovesPinnedSubtitleAndRecenterIconAndWiresActions() {
        var locationClicks = 0
        var methodClicks = 0
        val state = baseCompassState(
            health = MagneticHealth.CLEAN,
            aligned = true,
            pinned = true,
            weakGpsMeters = 85f,
        )

        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    onChangeLocationClick = { locationClicks++ },
                    onOpenMethodPicker = { methodClicks++ },
                )
            }
        }

        // Guidance strip shows city & angle (136°) with NO "SE" suffix
        val expectedStrip = str(R.string.qibla_compass_strip_aligned_city, "Cairo", 136)
        rule.onNodeWithText(expectedStrip).assertIsDisplayed()
        rule.onNodeWithText("SE", substring = true).assertDoesNotExist()

        // Single-icon Location Capsule shows Cairo + Tap to change (NO "Pinned" subtitle, NO second recenter button!)
        rule.onNodeWithText("Cairo").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_loc_tap_to_change)).assertIsDisplayed()
        rule.onNodeWithText("Pinned", substring = true).assertDoesNotExist()
        rule.onNodeWithText("85", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("qibla_compass_recenter_btn").assertDoesNotExist()

        rule.onNodeWithTag("qibla_compass_location_capsule").performClick()
        assertEquals(1, locationClicks)

        rule.onNodeWithTag("qibla_compass_other_ways_btn").performClick()
        assertEquals(1, methodClicks)
    }

    @Test
    fun unifiedLocationPicker_showsSymmetricIconOnlyPinUnpinAndGpsButtonsWithoutModePills() {
        var pinToggled = 0
        var gpsClicked = 0
        var confirmed = 0
        var currentState by mutableStateOf(
            baseCompassState(pinned = false).copy(
                mode = QiblaMode.PAN_PIN,
                isPanPinOpen = true,
                pendingPinLocation = cairo,
                panPinDraftMode = LocationPickerDraftMode.ONE_TIME,
            ),
        )

        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = currentState,
                    onTogglePanPinPinned = { pinToggled++ },
                    onMovePendingPinToGps = { gpsClicked++ },
                    onConfirmPinnedLocation = { confirmed++ },
                    panPinMapContent = { _, _, _, _, _, _, modifier -> Box(modifier = modifier) },
                )
            }
        }

        // No text "Pin" or "GPS mode" or "One-time" clutter on the map!
        rule.onNodeWithText("GPS mode", substring = true).assertDoesNotExist()
        rule.onNodeWithText("One-time", substring = true).assertDoesNotExist()

        val pinBounds = rule.onNodeWithTag("qibla_picker_pin_btn").getUnclippedBoundsInRoot()
        val gpsBounds = rule.onNodeWithTag("qibla_picker_gps_btn").getUnclippedBoundsInRoot()
        assertTrue("Pin button >= 48dp", (pinBounds.bottom - pinBounds.top) >= 48.dp)
        assertTrue("GPS button >= 48dp", (gpsBounds.bottom - gpsBounds.top) >= 48.dp)

        // Pin button starts unpinned (Pin cd), then toggles to Unpin cd when pinned
        rule.onNodeWithContentDescription(str(R.string.qibla_pin_location_cd)).assertIsDisplayed().performClick()
        assertEquals(1, pinToggled)

        rule.runOnIdle {
            currentState = currentState.copy(panPinDraftMode = LocationPickerDraftMode.PINNED)
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(str(R.string.qibla_unpin_location_cd)).assertIsDisplayed()

        rule.onNodeWithTag("qibla_picker_gps_btn").performClick()
        assertEquals(1, gpsClicked)

        rule.onNodeWithText(str(R.string.qibla_confirm_location)).performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun amberAndRedActions_triggerCalibrationAndMapAndHideMapOffline() {
        var calibrateClicks = 0
        var selectedMode: QiblaMode? = null
        var currentState by mutableStateOf(baseCompassState(health = MagneticHealth.CAUTION, online = true))

        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = currentState,
                    onOpenCalibrationHelp = { calibrateClicks++ },
                    onSelectMethod = { selectedMode = it },
                )
            }
        }

        // Amber online: Calibrate + Verify on Map
        rule.onNodeWithText(str(R.string.qibla_calibrate_cta)).assertIsDisplayed().performClick()
        assertEquals(1, calibrateClicks)
        rule.onNodeWithText(str(R.string.qibla_verify_map_cta)).assertIsDisplayed().performClick()
        assertEquals(QiblaMode.MANUAL_MAP, selectedMode)

        // Red online: Calibrate + Use Map
        selectedMode = null
        rule.runOnIdle { currentState = baseCompassState(health = MagneticHealth.JAMMED, online = true) }
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.qibla_suggest_align_map_cta)).assertIsDisplayed().performClick()
        assertEquals(QiblaMode.MANUAL_MAP, selectedMode)

        // Red offline: Calibrate only (Map CTA hidden cleanly)
        rule.runOnIdle { currentState = baseCompassState(health = MagneticHealth.JAMMED, online = false) }
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.qibla_calibrate_cta)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_suggest_align_map_cta)).assertDoesNotExist()
    }

    @Test
    fun rtlAndDarkTheme_keepZeroJumpAndTouchTargetsAccessible() {
        var currentState by mutableStateOf(baseCompassState(health = MagneticHealth.CLEAN))
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IslamNotifyTheme(darkTheme = true) {
                    QiblaScreen(uiState = currentState)
                }
            }
        }

        val normalCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
        val locBounds = rule.onNodeWithTag("qibla_compass_location_capsule").getUnclippedBoundsInRoot()
        val otherBounds = rule.onNodeWithTag("qibla_compass_other_ways_btn").getUnclippedBoundsInRoot()
        assertTrue("Location capsule height must be >= 48dp", (locBounds.bottom - locBounds.top) >= 48.dp)
        assertTrue("Other ways button height must be >= 48dp", (otherBounds.bottom - otherBounds.top) >= 48.dp)

        rule.runOnIdle { currentState = baseCompassState(health = MagneticHealth.JAMMED) }
        rule.waitForIdle()

        val jammedCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
        assertTrue(
            "RTL dark card height must not jump",
            abs((jammedCard.bottom - jammedCard.top).value - (normalCard.bottom - normalCard.top).value) <= 1.0f,
        )
        rule.onNodeWithContentDescription(str(R.string.qibla_help)).assertIsDisplayed()
    }

    @Test
    fun shortCompactViewport_fitsCompassControlsAndKeepsZeroJump() {
        var currentState by mutableStateOf(baseCompassState(health = MagneticHealth.CLEAN))
        rule.setContent {
            // Simulate a compact 360x560dp viewport (e.g., 640dp phone minus bottom navigation bar)
            Box(modifier = Modifier.size(width = 360.dp, height = 560.dp)) {
                IslamNotifyTheme {
                    QiblaScreen(uiState = currentState)
                }
            }
        }

        val normalCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
        val normalDock = rule.onNodeWithTag("qibla_compass_location_capsule").getUnclippedBoundsInRoot()
        assertTrue(
            "Bottom dock must fit inside compact 560dp viewport without pushing off-screen (bottom=${normalDock.bottom})",
            normalDock.bottom <= 560.dp + 4.dp,
        )

        rule.runOnIdle { currentState = baseCompassState(health = MagneticHealth.JAMMED) }
        rule.waitForIdle()
        val jammedCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
        assertTrue(
            "Compact viewport must have 0px jump between Normal and Red",
            abs((jammedCard.bottom - jammedCard.top).value - (normalCard.bottom - normalCard.top).value) <= 1.0f,
        )
        rule.onNodeWithText(str(R.string.qibla_calibrate_cta)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_suggest_align_map_cta)).assertIsDisplayed()
    }

    @Test
    fun hugeFontScale1_8x_stacksCleanlyWithZeroJumpAndReachableControls() {
        var currentState by mutableStateOf(baseCompassState(health = MagneticHealth.CLEAN, pinned = true))
        rule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.8f),
            ) {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    IslamNotifyTheme {
                        QiblaScreen(uiState = currentState)
                    }
                }
            }
        }

        val normalCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()

        rule.runOnIdle { currentState = baseCompassState(health = MagneticHealth.JAMMED, pinned = true) }
        rule.waitForIdle()

        val jammedCard = rule.onNodeWithTag("qibla_compass_guidance_card").getUnclippedBoundsInRoot()
        assertTrue(
            "1.8x font scale must keep identical card height across Normal and Red",
            abs((jammedCard.bottom - jammedCard.top).value - (normalCard.bottom - normalCard.top).value) <= 1.0f,
        )
        // Both stacked guidance CTAs and stacked bottom dock controls remain reachable & displayed
        rule.onNodeWithText(str(R.string.qibla_suggest_align_map_cta)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_calibrate_cta)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("qibla_compass_location_capsule").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("qibla_compass_other_ways_btn").performScrollTo().assertIsDisplayed()
        val locBounds = rule.onNodeWithTag("qibla_compass_location_capsule").getUnclippedBoundsInRoot()
        assertTrue("Location capsule >= 48dp at 1.8x", (locBounds.bottom - locBounds.top) >= 48.dp)
    }

    @Test
    fun compactViewport1_8xFontScaleWhileTilted_showsHoldFlatWithoutTruncationOrDuplicateCompassSemantics() {
        val tiltedState = baseCompassState(health = MagneticHealth.CLEAN, tilted = true)
        rule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.8f),
            ) {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    IslamNotifyTheme {
                        QiblaScreen(uiState = tiltedState)
                    }
                }
            }
        }

        val holdFlatText = str(R.string.qibla_hold_flat)
        val holdFlatNodes = rule.onAllNodesWithText(holdFlatText)
        val holdFlatCount = holdFlatNodes.fetchSemanticsNodes().size
        assertTrue("Expected 'Hold phone flat' to be rendered when tilted", holdFlatCount >= 1)
        for (i in 0 until holdFlatCount) {
            val node = holdFlatNodes[i]
            node.performScrollTo().assertIsDisplayed()
            val semanticsNode = node.fetchSemanticsNode()
            val getTextLayout = semanticsNode.config[SemanticsActions.GetTextLayoutResult].action
            val layouts = mutableListOf<TextLayoutResult>()
            val gotLayout = getTextLayout?.invoke(layouts) == true
            assertTrue("Expected TextLayoutResult for '$holdFlatText' node $i", gotLayout && layouts.isNotEmpty())
            assertTrue(
                "'$holdFlatText' node $i must not truncate/overflow at 360x640dp 1.8x font scale",
                !layouts.first().hasVisualOverflow,
            )
        }

        val compassCdNodes = rule
            .onAllNodesWithContentDescription(str(R.string.qibla_compass_offline_cd))
            .fetchSemanticsNodes()
        assertEquals(
            "Expected zero duplicate '${str(R.string.qibla_compass_offline_cd)}' semantics nodes",
            1,
            compassCdNodes.size,
        )
    }

    @Test
    fun sensorTimeoutOnline_showsTimeoutTitleAndUseMapCtaInsteadOfInfiniteLoading() {
        var selectedMode: QiblaMode? = null
        val timedOutState = baseCompassState(
            health = MagneticHealth.UNAVAILABLE,
            online = true,
            loading = false,
        ).copy(
            compassHeadingLocation = null,
            compassFieldLocation = null,
            compassHeadingHealth = MagneticHealth.UNAVAILABLE,
            compassFieldHealth = MagneticHealth.UNAVAILABLE,
            hasCompassSensorTimedOut = true,
            suggestion = QiblaSuggestion.SWITCH_TO_MANUAL_MAP,
        )

        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = timedOutState,
                    onSelectMethod = { selectedMode = it },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_compass_loading_card_title)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.qibla_compass_timeout_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_suggest_align_map_cta)).assertIsDisplayed().performClick()
        assertEquals(QiblaMode.MANUAL_MAP, selectedMode)
    }
}
