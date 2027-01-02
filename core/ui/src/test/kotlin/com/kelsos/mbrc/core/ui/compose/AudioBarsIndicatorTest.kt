package com.kelsos.mbrc.core.ui.compose

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.test.junit4.createComposeRule
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.PlayerState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class AudioBarsIndicatorTest {
  @get:Rule
  val compose = createComposeRule()

  @Test
  fun onlyTheConnectedPlayingTrackAnimates() {
    fun bars(state: PlayerState, connected: Boolean = true, path: String? = "track") =
      AudioBarsState.forTrack(path, "track", connected, state)

    assertThat(bars(PlayerState.Playing)).isEqualTo(AudioBarsState.Playing)
    assertThat(bars(PlayerState.Paused)).isEqualTo(AudioBarsState.Idle)
    assertThat(bars(PlayerState.Stopped)).isEqualTo(AudioBarsState.Idle)
    assertThat(bars(PlayerState.Undefined)).isEqualTo(AudioBarsState.Idle)
    assertThat(bars(PlayerState.Playing, connected = false)).isEqualTo(AudioBarsState.Hidden)
    assertThat(bars(PlayerState.Playing, path = "other")).isEqualTo(AudioBarsState.Hidden)
    assertThat(bars(PlayerState.Playing, path = null)).isEqualTo(AudioBarsState.Hidden)
    assertThat(AudioBarsState.forTrack("", "", true, PlayerState.Playing))
      .isEqualTo(AudioBarsState.Hidden)
  }

  @Test
  fun switchingToIdleStopsFrameRedraws() {
    val animated = mutableStateOf(true)
    var draws = 0
    compose.mainClock.autoAdvance = false
    compose.setContent {
      AudioBarsIndicator(
        animated = animated.value,
        modifier = Modifier.drawWithContent {
          draws++
          drawContent()
        }
      )
    }

    fun advance(): Int {
      compose.mainClock.advanceTimeBy(160)
      compose.waitForIdle()
      return draws
    }

    val playing = advance()
    assertThat(advance()).isGreaterThan(playing)
    animated.value = false
    val idle = advance()
    assertThat(advance()).isEqualTo(idle)
    animated.value = true
    val resumed = advance()
    assertThat(advance()).isGreaterThan(resumed)
  }
}
