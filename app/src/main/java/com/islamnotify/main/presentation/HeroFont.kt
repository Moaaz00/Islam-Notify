package com.islamnotify.main.presentation

import android.os.Build
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.islamnotify.R

/**
 * Readex for the home header's hero lines, with real weights taken from the variable font file.
 * [MainFont] loads the file once at its default weight (400), so Compose draws "Medium" as Regular
 * and fakes "Bold"; the rest of the app keeps that look on purpose.
 *
 * Font variations need API 26. Below it the family is the plain file, so the hero looks exactly
 * as before: 500 draws as Regular and 600 gets the synthetic bold the old 700 had.
 *
 * Opt-in: the resource-font overload that takes variation settings is still marked experimental.
 */
@OptIn(ExperimentalTextApi::class)
val HeroFont: FontFamily = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    FontFamily(
        Font(R.font.readex, FontWeight.Normal),
        Font(
            R.font.readex,
            FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(500))
        ),
        Font(
            R.font.readex,
            FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(600))
        )
    )
} else {
    FontFamily(Font(R.font.readex))
}
