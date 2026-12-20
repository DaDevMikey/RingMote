package io.github.dadevmikey.ringmote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.dadevmikey.ringmote.R

@Composable
internal fun RingLaunchReveal(onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 1_800, easing = LinearEasing))
        onFinished()
    }
    val background = colorResource(R.color.ring_launch_background)
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF202C3D), Color(0xFF0D131D), background))
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp).graphicsLayer {
                alpha = 1f - ((progress.value - 0.84f) / 0.16f).coerceIn(0f, 1f)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GalaxyRingRender(
                Modifier.widthIn(max = 356.dp).fillMaxWidth().graphicsLayer {
                    val enter = FastOutSlowInEasing.transform((progress.value / 0.4f).coerceIn(0f, 1f))
                    val scale = 0.86f + enter * 0.14f
                    scaleX = scale
                    scaleY = scale
                    rotationZ = -12f * (1f - enter)
                    alpha = 0.55f + enter * 0.45f
                },
                height = 230.dp
            )
            Text(
                stringResource(R.string.launch_tagline),
                modifier = Modifier.graphicsLayer {
                    val enter = FastOutSlowInEasing.transform(((progress.value - 0.14f) / 0.28f).coerceIn(0f, 1f))
                    alpha = enter
                    translationY = 14.dp.toPx() * (1f - enter)
                },
                textAlign = TextAlign.Center,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall
            )
        }
    }
}

@Composable
internal fun GalaxyRingRender(modifier: Modifier = Modifier, height: Dp) {
    Image(
        painterResource(R.drawable.ic_ring_launcher_foreground),
        contentDescription = null,
        modifier = modifier.height(height),
        contentScale = ContentScale.Crop
    )
}
