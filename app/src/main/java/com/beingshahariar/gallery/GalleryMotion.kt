package com.beingshahariar.gallery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Shared motion tokens. Keep scroll and gesture animation native; only animate layer properties. */
internal object GalleryMotion {
    const val Navigate = 340
    const val Exit = 220
    const val Viewer = 380
    const val Press = 90
    const val Release = 220
    const val Feedback = 180
    val Ease = CubicBezierEasing(.2f,0f,0f,1f)
    val ExitEase = CubicBezierEasing(.4f,0f,1f,1f)
}

@Composable
internal fun Modifier.galleryPress(
    source: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = .965f
): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(if (pressed && enabled) GalleryMotion.Press else GalleryMotion.Release, easing=GalleryMotion.Ease),
        label = "pressScale"
    )
    return graphicsLayer { scaleX=scale.value; scaleY=scale.value }
}

/** Entrance-only: no previous private or authentication content is retained. */
@Composable
internal fun Modifier.galleryEntrance(key: Any = Unit, duration: Int = GalleryMotion.Navigate): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f,tween(duration,easing=GalleryMotion.Ease)) }
    return graphicsLayer {
        val p=progress.value
        alpha=.78f+.22f*p
        translationY=10.dp.toPx()*(1f-p)
    }
}

@Composable
internal fun Modifier.galleryClickable(onClick:()->Unit):Modifier {
    val interaction=remember{MutableInteractionSource()}
    return galleryPress(interaction,pressedScale=.985f)
        .clickable(interactionSource=interaction,indication=LocalIndication.current,onClick=onClick)
}
