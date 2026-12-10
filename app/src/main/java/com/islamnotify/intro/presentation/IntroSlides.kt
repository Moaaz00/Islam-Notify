package com.islamnotify.intro.presentation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.LocaleListCompat
import com.islamnotify.R
import com.islamnotify.common.navigation.BottomTab
import java.util.Locale

/**
 * Room each page leaves at the bottom for the wave drawn over it: the wave's height, which
 * [IntroScreen] sizes from the page (see [IntroRules.waveHeight]).
 */
internal val LocalIntroWaveHeight = staticCompositionLocalOf { 140.dp }

/**
 * Loads the app launcher icon as a [Painter]. The launcher icon is an adaptive-icon XML, which
 * painterResource() cannot decode, so it is rasterized to a bitmap first.
 */
@Composable
private fun rememberAppIconPainter(): Painter {
    val context = LocalContext.current
    val imageBitmap = remember {
        val drawable = ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round)!!
        drawable.toBitmap().asImageBitmap()
    }
    return BitmapPainter(imageBitmap)
}

/** A page's scrolling column, clear of the wave at the bottom. */
@Composable
internal fun IntroPageColumn(
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 24.dp,
                end = 24.dp,
                top = 28.dp,
                bottom = LocalIntroWaveHeight.current + 16.dp
            ),
        horizontalAlignment = horizontalAlignment
    ) {
        content()
    }
}

@Composable
internal fun PageTitle(text: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
internal fun PageNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

/** 1 · Welcome, with the language chip. */
@Composable
internal fun WelcomePage() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wave = LocalIntroWaveHeight.current
        // Smaller on short pages (landscape, large text), so the title shows without scrolling.
        val spacing = IntroRules.welcomeSpacing(maxHeight.value, wave.value, LocalDensity.current.fontScale)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                // Centred in the page while it fits, scrolling when it doesn't (large text).
                .heightIn(min = maxHeight)
                .padding(horizontal = 32.dp)
                .padding(top = spacing.topDp.dp, bottom = wave),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = rememberAppIconPainter(),
                contentDescription = null,
                modifier = Modifier.size(spacing.iconDp.dp)
            )
            Spacer(Modifier.height(spacing.gapDp.dp))
            PageTitle(
                text = stringResource(R.string.intro_welcome_title),
                subtitle = stringResource(R.string.intro_welcome_text)
            )
        }
        LanguageChip(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 16.dp)
        )
    }
}

/**
 * Switches the app between English and Arabic at once (the activity is recreated on this page).
 * The chip names the other language in that language.
 */
@Composable
private fun LanguageChip(modifier: Modifier = Modifier) {
    val current = LocalConfiguration.current.locales[0]
    val target = Locale.forLanguageTag(IntroRules.otherLanguage(current.language))
    val name = target.getDisplayLanguage(target).replaceFirstChar { it.titlecase(target) }
    val description = stringResource(R.string.intro_switch_language, name)
    AssistChip(
        onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.create(target)) },
        // Marked with its language, so TalkBack reads it in that language's voice.
        label = { Text(AnnotatedString(name, SpanStyle(localeList = LocaleList(target.toLanguageTag())))) },
        modifier = modifier.semantics { contentDescription = description }
    )
}

private data class Feature(@param:DrawableRes val icon: Int, @param:StringRes val title: Int, @param:StringRes val text: Int)

/** 2 · What's in the app: only the features whose tab this build shows. */
@Composable
internal fun FeaturesPage() {
    val context = LocalContext.current
    val features = remember {
        val tabs = BottomTab.visible(context)
        buildList {
            add(Feature(R.drawable.ic_notification_filled, R.string.intro_feature_notification_title, R.string.intro_feature_notification_text))
            add(Feature(R.drawable.ic_sounds_loud, R.string.intro_feature_azan_title, R.string.intro_feature_azan_text))
            if (BottomTab.ALARMS in tabs) {
                add(Feature(R.drawable.ic_drawer_clock, R.string.intro_feature_alarms_title, R.string.intro_feature_alarms_text))
            }
            if (BottomTab.ATHKAR in tabs) {
                add(Feature(R.drawable.ic_athkar_tab, R.string.intro_feature_athkar_title, R.string.intro_feature_athkar_text))
            }
            if (BottomTab.CALENDAR in tabs) {
                add(Feature(R.drawable.ic_drawer_calendar, R.string.intro_feature_calendar_title, R.string.intro_feature_calendar_text))
            }
            add(Feature(R.drawable.ic_more_features, R.string.intro_feature_other_title, R.string.intro_feature_other_text))
        }
    }
    IntroPageColumn {
        PageTitle(stringResource(R.string.intro_features_title))
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            features.forEach { FeatureRow(it) }
        }
    }
}

@Composable
private fun FeatureRow(feature: Feature) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(feature.icon), contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(feature.title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(feature.text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
