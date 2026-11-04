package com.alen.musicapp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alen.musicapp.ui.theme.Accent
import com.alen.musicapp.ui.theme.Gajraj
import com.alen.musicapp.ui.theme.Ink
import com.alen.musicapp.ui.theme.Paper

/** The six ink-on-label combinations a playlist's label can have; saved by name in playlists.json. */
enum class VhsStyle(val ink: Color, val label: Color) {
    BlackOnWhite(Ink, Paper),
    WhiteOnBlack(Paper, Ink),
    AccentOnWhite(Accent, Paper),
    AccentOnBlack(Accent, Ink),
    BlackOnAccent(Ink, Accent),
    WhiteOnAccent(Paper, Accent);

    companion object {
        // The accent was red before it was green, and labels were saved as e.g. "RedOnWhite".
        fun named(name: String) = entries.firstOrNull { it.name == name.replace("Red", "Accent") }
    }
}

/** A playlist as the narrow paper label on the spine of a VHS, its name in Gajraj One. */
@Composable
fun VhsLabel(name: String, style: VhsStyle, modifier: Modifier = Modifier, detail: String? = null, height: Dp = 44.dp) {
    Box(
        modifier.fillMaxWidth().height(height)
            .background(style.label)
            // A faint edge, so a black label still reads as a label on the black page.
            .border(1.dp, Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp),
    ) {
        // Centred on the whole label; the side padding keeps a long name clear of the count.
        Text(
            name,
            fontFamily = Gajraj,
            fontSize = (height.value * 0.42f).sp, // Gajraj is wide and tall, so a bit smaller than half the label
            color = style.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = if (detail != null) 28.dp else 0.dp),
        )
        detail?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = style.ink.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** Picks one of the six labels, each shown with the playlist's own name. */
@Composable
fun VhsStyleDialog(name: String, current: VhsStyle, onPick: (VhsStyle) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Etichetta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VhsStyle.entries.forEach { style ->
                    VhsLabel(
                        name,
                        style,
                        // The current one is marked with an outline in the accent colour.
                        Modifier.then(if (style == current) Modifier.border(2.dp, Accent).padding(3.dp) else Modifier)
                            .clickable { onPick(style); onDismiss() },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
