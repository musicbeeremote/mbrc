package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.state.ShuffleMode
import com.kelsos.mbrc.core.common.state.StarRating
import com.kelsos.mbrc.core.common.test.testDispatcher
import com.kelsos.mbrc.core.common.test.testDispatchers
import com.kelsos.mbrc.core.networking.client.MessageQueueImpl
import com.kelsos.mbrc.core.networking.client.SocketMessage
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCaseImpl
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LegacyPlaybackControlsTest {
  private val queue = MessageQueueImpl()
  private val controls = LegacyPlaybackControls { UserActionUseCaseImpl(queue, testDispatchers) }

  @Test
  fun `direct and queued controls each produce exactly one V4 command`() = runTest(testDispatcher) {
    val commands = mapOf(
      PlaybackCommand.Play to SocketMessage("playerplay", true),
      PlaybackCommand.Pause to SocketMessage("playerpause", true),
      PlaybackCommand.PlayPause to SocketMessage("playerplaypause", true),
      PlaybackCommand.Next to SocketMessage("playernext", true),
      PlaybackCommand.Previous to SocketMessage("playerprevious", true),
      PlaybackCommand.Stop to SocketMessage("playerstop", true),
      PlaybackCommand.ToggleShuffle to SocketMessage("playershuffle", "toggle"),
      PlaybackCommand.ToggleRepeat to SocketMessage("playerrepeat", "toggle"),
      PlaybackCommand.ToggleScrobbling to SocketMessage("scrobbler", "toggle")
    )
    assertThat(commands.keys).containsExactlyElementsIn(PlaybackCommand.entries)
    queue.messages.test {
      for ((command, expected) in commands) {
        controls.send(command)
        assertThat(awaitItem()).isEqualTo(expected)
        expectNoEvents()
        controls.enqueue(command)
        runCurrent()
        assertThat(awaitItem()).isEqualTo(expected)
        expectNoEvents()
      }
    }
  }

  @Test
  fun `seek preserves milliseconds and explicit shuffle differs from toggle`() =
    runTest(testDispatcher) {
      queue.messages.test {
        controls.seek(90_000L)
        assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayingposition", 90_000L))
        controls.setShuffle(ShuffleMode.Shuffle)
        assertThat(awaitItem()).isEqualTo(SocketMessage("playershuffle", "shuffle"))
        controls.setShuffle(ShuffleMode.Off)
        assertThat(awaitItem()).isEqualTo(SocketMessage("playershuffle", "off"))
        expectNoEvents()
      }
    }

  @Test
  fun `reading clearing bombing and setting stars have distinct payloads`() =
    runTest(testDispatcher) {
      queue.messages.test {
        controls.requestRating()
        assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayingrating", true))
        controls.rate(StarRating.Unrated)
        assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayingrating", ""))
        controls.rate(StarRating.Bomb)
        assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayingrating", 0f))
        for (step in 1..10) {
          controls.rate(StarRating.Stars(step / 2f))
          assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayingrating", step / 2f))
        }
        expectNoEvents()
      }
    }

  @Test
  fun `opposite feedback clears the old mark first and unchanged feedback does nothing`() =
    runTest(testDispatcher) {
      queue.messages.test {
        controls.setFeedback(LfmRating.Normal, LfmRating.Loved)
        controls.setFeedback(LfmRating.Loved, LfmRating.Loved)
        controls.setFeedback(LfmRating.Loved, LfmRating.Banned)
        controls.setFeedback(LfmRating.Banned, LfmRating.Loved)
        controls.setFeedback(LfmRating.Loved, LfmRating.Normal)
        for (value in listOf("Love", "toggle", "Ban", "toggle", "Love", "toggle")) {
          assertThat(awaitItem()).isEqualTo(SocketMessage("nowplayinglfmrating", value))
        }
        expectNoEvents()
      }
    }
}
