package com.alen.musicapp.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.alen.musicapp.R

/** Sedgwick Ave Display (Google Fonts, OFL), a graffiti tag: only for the SKRATCH name, on the Home and the opening screen. */
val Graffiti = FontFamily(Font(R.font.sedgwick_ave_display))

// Bold titles, like Spotify's page and row headings.
val Typography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.Bold),
    )
}
