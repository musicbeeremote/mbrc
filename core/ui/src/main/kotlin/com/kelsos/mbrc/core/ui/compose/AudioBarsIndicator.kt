package com.kelsos.mbrc.core.ui.compose

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kelsos.mbrc.core.common.state.PlayerState

private const val MIN_HEIGHT_FRACTION = 0.1f
private const val MAX_HEIGHT_FRACTION = 1f
private val BAR_CORNER_RADIUS = 1.dp

private const val BAR_COUNT = 3

enum class AudioBarsState {
  Hidden,
  Idle,
  Playing;

  companion object {
    fun forTrack(
      path: String?,
      currentPath: String,
      connected: Boolean,
      state: PlayerState
    ): AudioBarsState = when {
      !connected || path != currentPath || currentPath.isBlank() -> Hidden
      state == PlayerState.Playing -> Playing
      else -> Idle
    }
  }
}

@Composable
fun AudioBarsIndicator(
  animated: Boolean,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.primary,
  barWidth: Dp = 3.dp,
  barMaxHeight: Dp = 16.dp,
  barSpacing: Dp = 2.dp
) {
  val bars = if (animated) animatedBarHeights() else null

  // Read animation state during drawing to avoid recomposing the row every frame.
  Canvas(
    modifier = modifier.size(
      width = barWidth * BAR_COUNT + barSpacing * (BAR_COUNT - 1),
      height = barMaxHeight
    )
  ) {
    val widthPx = barWidth.toPx()
    val stridePx = widthPx + barSpacing.toPx()
    val radius = CornerRadius(BAR_CORNER_RADIUS.toPx(), BAR_CORNER_RADIUS.toPx())

    for (index in 0 until BAR_COUNT) {
      val fraction = bars?.get(index)?.value ?: MIN_HEIGHT_FRACTION
      val barHeight = size.height * fraction.coerceIn(MIN_HEIGHT_FRACTION, MAX_HEIGHT_FRACTION)
      drawRoundRect(
        color = color,
        topLeft = Offset(index * stridePx, size.height - barHeight),
        size = Size(widthPx, barHeight),
        cornerRadius = radius
      )
    }
  }
}

@Composable
private fun animatedBarHeights(): Array<State<Float>> {
  val infiniteTransition = rememberInfiniteTransition(label = "audio_bars")

  val bar1Height = infiniteTransition.animateFloat(
    initialValue = 0.3f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 400, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "bar1"
  )

  val bar2Height = infiniteTransition.animateFloat(
    initialValue = 0.5f,
    targetValue = 0.2f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 300, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "bar2"
  )

  val bar3Height = infiniteTransition.animateFloat(
    initialValue = 0.2f,
    targetValue = 0.8f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 500, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "bar3"
  )

  return remember(bar1Height, bar2Height, bar3Height) {
    arrayOf(bar1Height, bar2Height, bar3Height)
  }
}
