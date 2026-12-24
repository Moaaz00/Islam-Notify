package com.islamnotify.qibla.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.main.presentation.tightTextStyle
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix

/**
 * North-up **Pan the Map** (Pin Mode) section with Search-on-Submit, fixed center Uber-style
 * teardrop pin, weak-GPS amber hint, drifted GPS dot + accuracy halo,
 * and short-screen-safe Confirm / Cancel actions.
 */
@Composable
internal fun QiblaPanPinSection(
    uiState: QiblaUiState,
    mapHeight: Dp,
    stackButtons: Boolean,
    sectionGap: Dp,
    onSearchQueryChanged: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onSearchResultSelected: (QiblaSearchResult) -> Unit,
    onPanPinCameraTargetChanged: (GeoPoint) -> Unit,
    onPanPinDragStateChanged: (Boolean) -> Unit,
    onMovePendingPinToGps: () -> Unit,
    onConfirmLocation: () -> Unit,
    onCancel: () -> Unit,
    panPinMapContent: @Composable (
        target: GeoPoint,
        zoom: Double,
        cameraMoveToken: Int,
        gpsFix: LocationFix?,
        onCameraMoveStarted: () -> Unit,
        onCameraIdle: (GeoPoint) -> Unit,
        modifier: Modifier,
    ) -> Unit,
) {
    val palette = rememberQiblaPalette()
    val focusManager = LocalFocusManager.current
    val pendingTarget = uiState.pendingPinLocation
        ?: uiState.locationState.selectedLocation
        ?: uiState.locationState.gpsFix?.point
        ?: QiblaViewModel.DEFAULT_PAN_PIN_CENTER
    val mapShape = RoundedCornerShape(20.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Concise title & instruction
        Text(
            text = stringResource(R.string.qibla_pan_pin_title),
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = MainFont,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.qibla_pan_pin_subtitle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            lineHeight = 17.sp,
        )

        // Calm amber hint when indoor GPS is weak (> 25m accuracy with Fine permission) OR when
        // only Approximate location permission was granted.
        val locationHintText = when {
            uiState.showWeakGpsHintInPanPin -> {
                val accuracy = uiState.locationState.gpsFix?.accuracyMeters
                    ?.takeIf { it.isFinite() && it > 0f }
                    ?.toInt()
                if (accuracy != null) {
                    stringResource(R.string.qibla_gps_weak_hint_meters, accuracy)
                } else {
                    stringResource(R.string.qibla_gps_weak_hint)
                }
            }
            uiState.showApproximateLocationHintInPanPin ->
                stringResource(R.string.qibla_gps_approx_hint)
            else -> null
        }
        AnimatedVisibility(
            visible = locationHintText != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = sectionGap),
                shape = RoundedCornerShape(12.dp),
                color = palette.cautionSoft,
                border = BorderStroke(1.dp, palette.caution.copy(alpha = 0.30f)),
            ) {
                Text(
                    text = locationHintText.orEmpty(),
                    color = palette.caution,
                    fontFamily = MainFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(sectionGap))

        // Search-on-Submit bar (never triggers geocoding per keystroke)
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChanged,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            placeholder = {
                Text(
                    text = stringResource(R.string.qibla_search_hint),
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChanged("") },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.qibla_search_clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            onSubmitSearch()
                        },
                        enabled = uiState.searchQuery.isNotBlank() && !uiState.isSearching,
                        modifier = Modifier.size(44.dp),
                    ) {
                        if (uiState.isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.qibla_search_action),
                                tint = if (uiState.searchQuery.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    onSubmitSearch()
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )

        // Collapsible search results card (capped height so map & buttons stay accessible on 320x568)
        AnimatedVisibility(
            visible = uiState.isSearching || uiState.searchResults.isNotEmpty() || uiState.hasSearched,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp,
            ) {
                when {
                    uiState.isSearching -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.qibla_search_searching),
                                fontFamily = MainFont,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    uiState.searchResults.isNotEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 168.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (uiState.isSearchOfflineFallback) {
                                Text(
                                    text = stringResource(R.string.qibla_search_offline_badge),
                                    color = palette.caution,
                                    fontFamily = MainFont,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 2.dp),
                                )
                            }
                            uiState.searchResults.forEachIndexed { index, result ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        thickness = 0.5.dp,
                                    )
                                }
                                SearchResultRow(
                                    result = result,
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSearchResultSelected(result)
                                    },
                                )
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = stringResource(R.string.qibla_search_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = MainFont,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(sectionGap))

        // North-up rounded rectangle map container with fixed Uber-style teardrop pin
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .shadow(elevation = 6.dp, shape = mapShape)
                .clip(mapShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            panPinMapContent(
                pendingTarget,
                uiState.panPinZoom,
                uiState.panPinCameraMoveToken,
                uiState.locationState.gpsFix,
                { onPanPinDragStateChanged(true) },
                onPanPinCameraTargetChanged,
                Modifier.fillMaxSize(),
            )

            // Fixed subtle North (N / ش) badge in top-start corner
            NorthUpBadge(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )

            // Fixed center Uber-style teardrop SVG pin (lifts gently while dragging)
            CenterTeardropPin(
                isDragging = uiState.isPinDragging,
                modifier = Modifier.align(Alignment.Center),
            )

            // Jump pan camera back to the blue GPS dot when available
            if (uiState.locationState.gpsFix != null) {
                Surface(
                    onClick = onMovePendingPinToGps,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .size(44.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 3.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_my_location),
                            contentDescription = stringResource(R.string.qibla_jump_to_gps_cd),
                            tint = Color(0xFF1A73E8),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(sectionGap))

        // Confirm location / Cancel actions (>= 48dp touch targets; stack when narrow or large font)
        PanPinActionButtons(
            stackVertically = stackButtons,
            onConfirm = onConfirmLocation,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun SearchResultRow(
    result: QiblaSearchResult,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_location_pin),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = result.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = MainFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!result.region.isNullOrBlank()) {
                Text(
                    text = result.region,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = MainFont,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NorthUpBadge(modifier: Modifier = Modifier) {
    val palette = rememberQiblaPalette()
    val cd = stringResource(R.string.qibla_north_badge_cd)
    Surface(
        modifier = modifier.semantics { contentDescription = cd },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Canvas(modifier = Modifier.size(8.dp)) {
                val p = Path().apply {
                    moveTo(size.width / 2f, 0f)
                    lineTo(size.width, size.height)
                    lineTo(size.width / 2f, size.height * 0.72f)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(p, color = palette.terra)
            }
            Text(
                text = stringResource(R.string.qibla_cardinal_n),
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = MainFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = tightTextStyle,
            )
        }
    }
}

/**
 * Fixed Uber-style teardrop SVG pin centered over the Pan/Pin map target.
 * Tip sits directly on the map center when idle; pin lifts gently while dragging.
 */
@Composable
private fun CenterTeardropPin(
    isDragging: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val cd = stringResource(R.string.qibla_pin_cd)
    val liftDp by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 0.dp,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "pinLift",
    )
    val shadowScale by animateFloatAsState(
        targetValue = if (isDragging) 0.65f else 1f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "pinShadowScale",
    )
    val shadowAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0.22f else 0.36f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "pinShadowAlpha",
    )

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 96.dp)
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        // Ground contact shadow pinned exactly at map center
        Canvas(modifier = Modifier.size(20.dp, 8.dp)) {
            val w = size.width * shadowScale
            val h = size.height * shadowScale
            drawOval(
                color = Color.Black.copy(alpha = shadowAlpha),
                topLeft = Offset((size.width - w) / 2f, (size.height - h) / 2f),
                size = Size(w, h),
            )
        }

        // Teardrop pin whose tip lands on exact Box center when liftDp == 0.dp
        Canvas(
            modifier = Modifier
                .size(width = 36.dp, height = 46.dp)
                .offset { IntOffset(0, ((-23).dp - liftDp).roundToPx()) },
        ) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val pinPath = Path().apply {
                moveTo(cx, h)
                cubicTo(cx - w * 0.08f, h * 0.78f, w * 0.06f, h * 0.56f, w * 0.06f, h * 0.36f)
                cubicTo(w * 0.06f, h * 0.14f, w * 0.25f, h * 0.02f, cx, h * 0.02f)
                cubicTo(w * 0.75f, h * 0.02f, w * 0.94f, h * 0.14f, w * 0.94f, h * 0.36f)
                cubicTo(w * 0.94f, h * 0.56f, cx + w * 0.08f, h * 0.78f, cx, h)
                close()
            }
            drawPath(path = pinPath, color = palette.good)
            drawPath(
                path = pinPath,
                color = Color.White,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Crisp inner white dot for Uber-style focal clarity
            drawCircle(
                color = Color.White,
                radius = w * 0.16f,
                center = Offset(cx, h * 0.36f),
            )
        }
    }
}

@Composable
private fun PanPinActionButtons(
    stackVertically: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val renderConfirm: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = onConfirm,
            modifier = modifier.heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.qibla_confirm_location),
                fontFamily = MainFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    val renderCancel: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedButton(
            onClick = onCancel,
            modifier = modifier.heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.qibla_cancel),
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = MainFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            renderConfirm(Modifier.fillMaxWidth())
            renderCancel(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            renderCancel(Modifier.weight(1f))
            renderConfirm(Modifier.weight(1f))
        }
    }
}
