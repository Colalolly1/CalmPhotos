package com.calmphotos.ui

import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationInstance
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Pressing draws nothing extra. The default press highlight is a grey wash
 * that fades out, and on E-Ink the fade leaves ghosts. MainActivity provides
 * this at the root, so every clickable in the app goes without.
 */
object NoIndication : Indication {
    private object Plain : IndicationInstance {
        override fun ContentDrawScope.drawIndication() { drawContent() }
    }

    @Composable
    override fun rememberUpdatedInstance(interactionSource: InteractionSource): IndicationInstance = Plain
}

/**
 * True where the words sit on black: over a picture in the viewer, and in the
 * editor. There they are drawn white, and a filled word is black on white.
 */
val LocalOnBlack = staticCompositionLocalOf { false }

/** Words, not icons: the whole app is operated by tapping plain labels. Never less than 48dp to hit. */
@Composable
fun Word(text: String, quiet: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val soft = quiet || !enabled
    Text(
        text = text,
        style = when {
            LocalOnBlack.current -> Type.word.copy(color = if (soft) Ink.dim else Ink.white)
            soft -> Type.wordQuiet
            else -> Type.word
        },
        modifier = modifier
            .clickable(enabled = enabled, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .wrapContentSize()
            .padding(horizontal = 8.dp),
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(0.5.dp).background(Ink.hairline))
}

@Composable
fun FilledWord(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val onBlack = LocalOnBlack.current
    Text(
        text = text,
        style = Type.word.copy(color = if (onBlack) Ink.black else Ink.white),
        textAlign = TextAlign.Center,
        modifier = modifier.background(if (onBlack) Ink.white else Ink.black).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 11.dp),
    )
}

@Composable
fun OutlinedWord(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text = text,
        style = Type.word,
        textAlign = TextAlign.Center,
        modifier = modifier.border(1.dp, Ink.black).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 10.dp),
    )
}

@Composable
fun Chip(label: String, selected: Boolean, snug: Boolean = false, onClick: () -> Unit) {
    // On black the chosen chip is the white one.
    val onBlack = LocalOnBlack.current
    val fill = if (selected != onBlack) Ink.black else Ink.white
    Box(
        Modifier
            .background(fill)
            .then(if (selected) Modifier else Modifier.border(1.dp, if (onBlack) Ink.dim else Ink.hairline))
            .clickable(onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            // Snug where a whole row of them has to fit across the screen.
            .padding(horizontal = if (snug) 9.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Type.label.copy(color = if (fill == Ink.black) Ink.white else Ink.black))
    }
}

/** Underlined tab word, the same device CalmLib uses for its format tabs. */
@Composable
fun TabWord(label: String, selected: Boolean, onClick: () -> Unit) {
    val onBlack = LocalOnBlack.current
    val strong = if (onBlack) Ink.white else Ink.black
    Column(
        Modifier.width(IntrinsicSize.Max).heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = Type.word.copy(color = if (selected) strong else if (onBlack) Ink.dim else Ink.grey),
            modifier = Modifier.padding(top = 12.dp, bottom = 7.dp),
        )
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) strong else Color.Transparent))
    }
}
