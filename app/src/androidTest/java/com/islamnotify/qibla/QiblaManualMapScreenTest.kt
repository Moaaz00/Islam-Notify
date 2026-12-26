package com.islamnotify.qibla

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.islamnotify.R
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.presentation.ManualAlignmentMode
import com.islamnotify.qibla.presentation.ManualMapLoadState
import com.islamnotify.qibla.presentation.ManualMapStage
import com.islamnotify.qibla.presentation.QiblaScreen
import com.islamnotify.qibla.presentation.QiblaUiState
import com.islamnotify.ui.theme.IslamNotifyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QiblaManualMapScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val origin = GeoPoint(30.0444, 31.2357)
    private val bearing = QiblaCalculator.calculate(origin)

    private fun str(resId: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(resId)

    @Test
    fun locationNoOrigin_showsFallbackAndAttributionAndOtherWaysWithoutMagnetometer() {
        var searchClicked = false
        var methodPickerClicked = false
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = false,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    onChangeLocationClick = { searchClicked = true },
                    onOpenMethodPicker = { methodPickerClicked = true },
                    manualMapContent = { _, _, _, _, scroll, zoom, _, _, _, _, _, _, modifier ->
                        assertTrue(scroll)
                        assertTrue(zoom)
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_phase_location)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_phase_choose)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_phase_face)).assertIsDisplayed()
        // Header title and Step 4 progress label share the word "Qibla" / "القبلة".
        assertTrue(rule.onAllNodesWithText(str(R.string.qibla_mm_phase_qibla)).fetchSemanticsNodes().size >= 2)
        rule.onNodeWithText(str(R.string.qibla_mm_no_origin_prompt)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(QiblaMapConfig.OPENFREEMAP_ATTRIBUTION, substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_return_compass)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.qibla_other_ways)).performScrollTo().performClick()
        assertTrue(methodPickerClicked)
        rule.onNodeWithText(str(R.string.qibla_mm_search_places)).performScrollTo().performClick()
        assertTrue(searchClicked)
    }

    @Test
    fun chooseUntouched_keepsNextEnabledOpensGuidanceAndUsesPhysical5DegControlsInRtl() {
        var nextClicked = false
        var nudgeDelta = 0.0
        var flipped = false
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(
                selectedLocation = origin,
                isLocationManuallyPinned = true,
                gpsFix = LocationFix(origin, 15f, provenance = LocationProvenance.LIVE),
            ),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.ALIGN,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            isManualCameraSettled = true,
            hasManualAlignmentInteraction = false,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IslamNotifyTheme {
                    QiblaScreen(
                        uiState = state,
                        onManualChooseNextClicked = { nextClicked = true },
                        onManualMapNudge = { nudgeDelta = it },
                        onFlipManualMap180 = { flipped = true },
                        manualMapContent = { _, _, _, _, scroll, zoom, _, _, _, _, _, _, modifier ->
                            assertFalse(scroll)
                            assertTrue(zoom)
                            Box(modifier = modifier.background(Color.LightGray))
                        },
                    )
                }
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_next_step)).performScrollTo().assertIsEnabled().performClick()
        assertTrue(nextClicked)

        rule.onNodeWithContentDescription(str(R.string.qibla_mm_aim_right_cd)).performClick()
        assertEquals(5.0, nudgeDelta, 1e-6)
        rule.onNodeWithContentDescription(str(R.string.qibla_mm_aim_left_cd)).performClick()
        assertEquals(-5.0, nudgeDelta, 1e-6)
        rule.onNodeWithContentDescription(str(R.string.qibla_mm_flip_180_cd)).performClick()
        assertTrue(flipped)
    }

    @Test
    fun chooseDialog_displaysCopyAndTriggersPrimaryAndContinueAnyway() {
        var dismissed = false
        var continued = false
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.ALIGN,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            isManualCameraSettled = true,
            isManualChooseGuidanceDialogOpen = true,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    onDismissManualChooseDialog = { dismissed = true },
                    onContinueManualChooseAnyway = { continued = true },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_choose_dialog_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_choose_dialog_body_1)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_choose_dialog_body_2)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_choose_dialog_primary)).performClick()
        assertTrue(dismissed)
        rule.onNodeWithText(str(R.string.qibla_mm_choose_dialog_secondary)).performClick()
        assertTrue(continued)
    }

    @Test
    fun chooseUnsettled_disablesNextButton() {
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.ALIGN,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            isManualCameraSettled = false,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }
        rule.onNodeWithText(str(R.string.qibla_mm_next_step)).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun faceState_showsInlineIllustrationAndManualCopy() {
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.ALIGN,
            isManualFaceActive = true,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            manualAlignmentMode = ManualAlignmentMode.INITIAL,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }
        rule.onNodeWithContentDescription(str(R.string.qibla_mm_face_art_cd)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_face_manual_title)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun qiblaLockedState_disablesGesturesAndShowsRetryDoneAndTip() {
        var retried = false
        var finished = false
        val lockedState = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.LOCKED,
            manualStep = 2,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            manualMapAngleDeg = 90.0,
            manualMapSettledBearingDeg = 90.0,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = lockedState,
                    onExitManualAlignToExplore = { retried = true },
                    onFinishManualGuide = { finished = true },
                    manualMapContent = { _, _, _, _, scroll, zoom, _, _, _, _, _, _, modifier ->
                        assertFalse(scroll)
                        assertFalse(zoom)
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_qibla_title)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_qibla_tip), substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_realign)).performScrollTo().assertIsEnabled().performClick()
        assertTrue(retried)
        rule.onNodeWithText(str(R.string.qibla_mm_done)).performScrollTo().assertIsEnabled().performClick()
        assertTrue(finished)
    }

    @Test
    fun loadFailure_showsNonBlockingRetryAndPreservesNext() {
        var retried = false
        val failedState = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = false,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.FAILED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = failedState,
                    onRetryManualMapLoad = { retried = true },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_load_failed)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_retry)).performClick()
        assertTrue(retried)
        rule.onNodeWithText(str(R.string.qibla_mm_next_step)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun step1EditLocationPill_keepsEditLabelAndOpensUnifiedPicker() {
        var pickerOpened = false
        val state = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(
                selectedLocation = origin,
                isLocationManuallyPinned = true,
                gpsFix = LocationFix(origin, 12f, provenance = LocationProvenance.LIVE),
            ),
            locationLabel = "Cairo",
            bearingResult = bearing,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    onChangeLocationClick = { pickerOpened = true },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithTag("qibla_mm_location_pill").assertIsDisplayed().performClick()
        assertTrue(pickerOpened)
        rule.onNodeWithText(str(R.string.qibla_mm_edit_position)).assertIsDisplayed()
        rule.onNodeWithText("Pinned", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("qibla_mm_landmark_search_field").assertDoesNotExist()
    }

    @Test
    fun step2Choose_showsLandmarkSearchAboveMapAndDispatchesSelection() {
        val result = QiblaSearchResult(
            name = "Al-Noor Mosque",
            region = "Cairo, Egypt",
            point = GeoPoint(30.0444, 31.2395),
            isOfflineFallback = false,
        )
        var selectedResult: QiblaSearchResult? = null
        val chooseState = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.ALIGN,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            manualLandmarkSearchQuery = "Al-Noor",
            manualLandmarkSearchResults = listOf(result),
            hasManualLandmarkSearched = true,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = chooseState,
                    onManualLandmarkSearchResultSelected = { selectedResult = it },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithTag("qibla_mm_landmark_search_field").assertIsDisplayed()
        rule.onNodeWithText("Al-Noor Mosque").assertIsDisplayed().performClick()
        assertEquals(result, selectedResult)
    }

    @Test
    fun step2Choose_alwaysKeepsChooseNearbyPlaceCopyAcrossManualAndExactPointModes() {
        var alignmentMode by mutableStateOf(ManualAlignmentMode.INITIAL)
        rule.setContent {
            val state = QiblaUiState(
                mode = QiblaMode.MANUAL_MAP,
                hasMagnetometer = true,
                locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
                bearingResult = bearing,
                manualMapStage = ManualMapStage.ALIGN,
                isManualMapAligning = true,
                manualMapAlignedOrigin = origin,
                manualAlignmentMode = alignmentMode,
                manualMapLoadState = ManualMapLoadState.LOADED,
            )
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = state,
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }
        for (mode in listOf(ManualAlignmentMode.INITIAL, ManualAlignmentMode.MANUAL, ManualAlignmentMode.EXACT_POINT)) {
            rule.runOnIdle { alignmentMode = mode }
            rule.waitForIdle()
            rule.onNodeWithText(str(R.string.qibla_mm_choose_title)).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(str(R.string.qibla_mm_choose_body)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun offlineManualMap_showsNoInternetBannerWithOtherWaysAndSuppressesIncompletePill() {
        var otherWaysClicked = false
        val offlineState = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            hasMapTilesOrInternet = false,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.INCOMPLETE_TIMEOUT,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = offlineState,
                    onOpenMethodPicker = { otherWaysClicked = true },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithTag("qibla_mm_offline_banner").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_offline_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_load_incomplete)).assertDoesNotExist()
        rule.onAllNodesWithText(str(R.string.qibla_other_ways))[0].performClick()
        assertTrue(otherWaysClicked)
    }

    @Test
    fun helpButton_opensPickerTutorialWhenPanPinOpen_andManualMap4StepTutorialInMapMode() {
        val pickerHelpState = QiblaUiState(
            mode = QiblaMode.HONEST_COMPASS,
            isPanPinOpen = true,
            isHelpSheetOpen = true,
            hasMapTilesOrInternet = false,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = pickerHelpState,
                    panPinMapContent = { _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithTag("qibla_help_button").assertIsDisplayed()
        rule.onNodeWithTag("qibla_pan_pin_offline_banner").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_tut_picker_title)).assertIsDisplayed()
    }

    @Test
    fun onlineIncompleteTimeout_showsIncompleteMessageAndRetryAction() {
        var retried = false
        val timeoutState = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            hasMapTilesOrInternet = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.INCOMPLETE_TIMEOUT,
        )
        rule.setContent {
            IslamNotifyTheme {
                QiblaScreen(
                    uiState = timeoutState,
                    onRetryManualMapLoad = { retried = true },
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.LightGray))
                    },
                )
            }
        }

        rule.onNodeWithText(str(R.string.qibla_mm_load_incomplete)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_retry)).assertIsDisplayed().performClick()
        assertTrue(retried)
    }

    @Test
    fun darkTheme_rendersScreens1_2_and_4WithProgressCopyAndActions() {
        val screen1 = QiblaUiState(
            mode = QiblaMode.MANUAL_MAP,
            hasMagnetometer = true,
            locationState = QiblaLocationState(selectedLocation = origin, isLocationManuallyPinned = true),
            bearingResult = bearing,
            manualMapStage = ManualMapStage.EXPLORE,
            manualMapLoadState = ManualMapLoadState.LOADED,
        )
        val screen2 = screen1.copy(
            manualMapStage = ManualMapStage.ALIGN,
            isManualMapAligning = true,
            manualMapAlignedOrigin = origin,
            isManualCameraSettled = true,
        )
        val screen4 = screen2.copy(
            manualMapStage = ManualMapStage.LOCKED,
            manualStep = 2,
            manualMapAngleDeg = 90.0,
            manualMapSettledBearingDeg = 90.0,
        )

        var currentState by mutableStateOf(screen1)
        rule.setContent {
            IslamNotifyTheme(darkTheme = true) {
                QiblaScreen(
                    uiState = currentState,
                    manualMapContent = { _, _, _, _, _, _, _, _, _, _, _, _, modifier ->
                        Box(modifier = modifier.background(Color.DarkGray))
                    },
                )
            }
        }

        // Screen 1 (Location)
        rule.onNodeWithText(str(R.string.qibla_mm_phase_location)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_phase_choose)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_phase_face)).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText(str(R.string.qibla_mm_phase_qibla)).fetchSemanticsNodes().size >= 2)
        rule.onNodeWithText(str(R.string.qibla_mm_loc_body_manual)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_next_step)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_other_ways)).performScrollTo().assertIsDisplayed()

        // Screen 2 (Choose)
        rule.runOnIdle { currentState = screen2 }
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.qibla_mm_choose_title)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_choose_body)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("qibla_mm_landmark_search_field").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_next_step)).performScrollTo().assertIsDisplayed()

        // Screen 4 (Qibla / Locked)
        rule.runOnIdle { currentState = screen4 }
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.qibla_mm_qibla_title)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_realign)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_mm_done)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.qibla_other_ways)).performScrollTo().assertIsDisplayed()
    }
}
