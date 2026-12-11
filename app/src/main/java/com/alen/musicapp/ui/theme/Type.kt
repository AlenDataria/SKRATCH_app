package com.alen.musicapp.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.alen.musicapp.R

/** Gajraj One (Google Fonts, OFL): playlist labels and the opening screen; everything else keeps the phone's font. */
val Gajraj = FontFamily(Font(R.font.gajraj_one))

// Bold titles, like Spotify's page and row headings.
val Typography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.Bold),
    )
}
