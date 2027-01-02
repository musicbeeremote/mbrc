package com.kelsos.mbrc

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.connection.ClientConnectionManager
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.playback.VolumeModifyUseCase
import com.kelsos.mbrc.core.common.settings.ChangeLogChecker
import com.kelsos.mbrc.core.common.state.AppStatePublisher
import com.kelsos.mbrc.core.common.state.BasicTrackInfo
import com.kelsos.mbrc.core.common.state.ClientObservation
import com.kelsos.mbrc.core.common.state.ConnectionStatePublisher
import com.kelsos.mbrc.core.common.state.LyricsObservation
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.state.PlayerStatusModel
import com.kelsos.mbrc.core.networking.client.MessageQueue
import com.kelsos.mbrc.core.networking.client.SocketMessage
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCase
import com.kelsos.mbrc.feature.playback.player.PlayerViewModel
import com.kelsos.mbrc.feature.settings.domain.SettingsManager
import com.kelsos.mbrc.utils.testDispatcher
import com.kelsos.mbrc.utils.testDispatcherModule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class PlayerObservationTest {
  @Test
  fun `two player collectors share the publishers without starting transport`() = runTest {
    val guards = module {
      single<ClientConnectionManager> { error("Observation started a connection manager") }
      single<MessageQueue> { error("Observation requested a command queue") }
    }
    val application = koinApplication { modules(appModule, guards) }
    try {
      val koin = application.koin
      val player = koin.get<PlayerObservation>()
      val client = koin.get<ClientObservation>()
      val state = koin.get<AppStatePublisher>()
      assertThat(player).isSameInstanceAs(client)
      val lyrics = koin.get<LyricsObservation>()
      assertThat(lyrics).isSameInstanceAs(client)
      assertThat(lyrics.lyrics).isSameInstanceAs(state.lyrics)
      assertThat(koin.get<PlaybackControls>()).isSameInstanceAs(client)
      val status = koin.get<ConnectionStatePublisher>()
      assertThat(client.connection).isSameInstanceAs(status.connection)
      assertThat(player.playerStatus).isSameInstanceAs(state.playerStatus)
      assertThat(player.playingPosition).isSameInstanceAs(state.playingPosition)
      assertThat(player.playingTrackRating).isSameInstanceAs(state.playingTrackRating)
      assertThat(player.playingTrackDetails).isSameInstanceAs(state.playingTrackDetails)
      player.playingTrack.test outer@{
        assertThat(awaitItem().title).isEmpty()
        client.playingTrack.test {
          assertThat(awaitItem().title).isEmpty()
          state.updatePlayingTrack(BasicTrackInfo(title = "Shared"))
          assertThat(awaitItem().title).isEqualTo("Shared")
          assertThat(this@outer.awaitItem().title).isEqualTo("Shared")
        }
      }
    } finally {
      application.close()
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `recreating the app graph routes each action only to its own queue`() =
    runTest(testDispatcher) {
      val first = koinApplication { modules(appModule, testDispatcherModule) }
      val oldQueue = first.koin.get<MessageQueue>()
      oldQueue.messages.test {
        try {
          first.koin.get<PlaybackControls>().enqueue(PlaybackCommand.Play)
          runCurrent()
          assertThat(awaitItem()).isEqualTo(SocketMessage("playerplay", true))
        } finally {
          first.close()
        }
        val second = koinApplication { modules(appModule, testDispatcherModule) }
        try {
          val newQueue = second.koin.get<MessageQueue>()
          assertThat(newQueue).isNotSameInstanceAs(oldQueue)
          newQueue.messages.test {
            second.koin.get<PlaybackControls>().enqueue(PlaybackCommand.Pause)
            runCurrent()
            assertThat(awaitItem()).isEqualTo(SocketMessage("playerpause", true))
            expectNoEvents()
          }
          expectNoEvents()
        } finally {
          second.close()
        }
      }
    }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `player observes pause and track replacement`() = runTest {
    val dependencies = module {
      single<ChangeLogChecker> { mockk(relaxed = true) }
      single<UserActionUseCase> { mockk() }
      single<VolumeModifyUseCase> { mockk() }
      single<SettingsManager> {
        mockk {
          every { showRatingOnPlayerFlow } returns flowOf(false)
          every { showAlbumArtistFlow } returns flowOf(false)
        }
      }
    }
    val application = koinApplication { modules(appModule, dependencies) }
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val state = application.koin.get<AppStatePublisher>()
      val player = application.koin.get<PlayerViewModel>()
      try {
        player.playingTrack.test {
          assertThat(awaitItem().title).isEmpty()
          val first = BasicTrackInfo(title = "First", coverUrl = "fixture://first")
          state.updatePlayingTrack(first)
          assertThat(awaitItem()).isEqualTo(first)
          player.playbackState.test {
            awaitItem()
            state.updatePlayerStatus(PlayerStatusModel(state = PlayerState.Playing))
            assertThat(awaitItem().playerState).isEqualTo(PlayerState.Playing)
            state.updatePlayerStatus(PlayerStatusModel(state = PlayerState.Paused))
            assertThat(awaitItem().playerState).isEqualTo(PlayerState.Paused)
            assertThat(player.playingTrack.value).isEqualTo(first)
          }
          val second = BasicTrackInfo(title = "Second")
          state.updatePlayingTrack(second)
          assertThat(awaitItem()).isEqualTo(second)
        }
      } finally {
        player.viewModelScope.coroutineContext.job.cancelAndJoin()
      }
    } finally {
      Dispatchers.resetMain()
      application.close()
    }
  }
}
