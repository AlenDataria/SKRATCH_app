package com.alen.musicapp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.alen.musicapp.ui.theme.Accent
import com.alen.musicapp.ui.theme.Graffiti
import kotlinx.coroutines.delay

/** "SKRATCH" in the graffiti font and the orange of the logo. */
@Composable
fun SkratchName(size: TextUnit, modifier: Modifier = Modifier) =
    Text("SKRATCH", fontFamily = Graffiti, fontSize = size, color = Accent, modifier = modifier)

/**
 * The opening screen: the tape and the name, over the app, fading out after a moment.
 * Drawn by the app rather than Android's own splash, which only fits a small round-cropped icon.
 */
@Composable
fun Splash() {
    // Saveable, so turning the phone doesn't show it again.
    var visible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1200)
        visible = false
    }
    AnimatedVisibility(visible, exit = fadeOut(tween(400))) {
        // Surface takes the touches, so nothing underneath reacts while it shows.
        // The logo and the name under it, on the app's background.
        Surface(Modifier.fillMaxSize()) {
            Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.skratch_logo), contentDescription = null, modifier = Modifier.fillMaxWidth(0.5f))
                SkratchName(56.sp, Modifier.padding(top = 16.dp))
            }
        }
    }
}
