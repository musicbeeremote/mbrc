package com.kelsos.mbrc.feature.minicontrol

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.settings.ArtistDisplaySettings
import com.kelsos.mbrc.core.common.state.BasicTrackInfo
import com.kelsos.mbrc.core.common.state.ConnectionStateFlow
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.state.PlayerStatusModel
import com.kelsos.mbrc.core.common.state.PlayingPosition
import com.kelsos.mbrc.core.common.state.TrackDetails
import com.kelsos.mbrc.core.common.test.testDispatcher
import com.kelsos.mbrc.core.common.test.testDispatcherModule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.inject

@RunWith(AndroidJUnit4::class)
class MiniControlViewModelTest : KoinTest {
  private val trackDetailsFlow = MutableStateFlow(TrackDetails.EMPTY)
  private val showAlbumArtistFlow = MutableSharedFlow<Boolean>(replay = 1)

  private val testModule =
    module {
      single<PlayerObservation> { mockk(relaxed = true) }
      single<PlaybackControls> { mockk(relaxed = true) }
      single<ConnectionStateFlow> { mockk(relaxed = true) }
      single<ArtistDisplaySettings> {
        object : ArtistDisplaySettings {
          override val showAlbumArtistFlow = this@MiniControlViewModelTest.showAlbumArtistFlow
        }
      }
      singleOf(::MiniControlViewModel)
    }

  private val viewModel: MiniControlViewModel by inject()
  private val appStateFlow: PlayerObservation by inject()
  private val controls: PlaybackControls by inject()
  private val connectionStateFlow: ConnectionStateFlow by inject()

  @Before
  fun setUp() {
    startKoin {
      modules(listOf(testModule, testDispatcherModule))
    }

    // Setup default mocks
    val playingTrack =
      BasicTrackInfo(
        artist = "Test Artist",
        title = "Test Title",
        album = "Test Album",
        path = "test/path",
        coverUrl = "test/cover/url"
      )
    val playingPosition = PlayingPosition(current = 30, total = 100)
    val playerStatus =
      PlayerStatusModel(
        mute = false,
        state = PlayerState.Playing,
        volume = 50
      )

    every { appStateFlow.playingTrack } returns MutableStateFlow(playingTrack)
    every { appStateFlow.playingPosition } returns MutableStateFlow(playingPosition)
    every { appStateFlow.playerStatus } returns MutableStateFlow(playerStatus)
    every { appStateFlow.playingTrackDetails } returns trackDetailsFlow
    coEvery { connectionStateFlow.isConnected } returns true
  }

  @After
  fun tearDown() {
    stopKoin()
  }

  @Test
  fun `the track is shown before the album artist setting has been read`() =
    runTest(testDispatcher) {
      viewModel.state.test {
        val state = awaitItem()
        assertThat(state.playingTrack.title).isEqualTo("Test Title")
        assertThat(state.displayArtist).isEqualTo("Test Artist")
      }
    }

  @Test
  fun `the artist line follows the album artist setting`() = runTest(testDispatcher) {
    trackDetailsFlow.value = TrackDetails(albumArtist = "Album Artist")

    viewModel.state.test {
      assertThat(awaitItem().displayArtist).isEqualTo("Test Artist")

      showAlbumArtistFlow.emit(true)

      val state = awaitItem()
      assertThat(state.displayArtist).isEqualTo("Album Artist")
      assertThat(state.playingTrack.artist).isEqualTo("Test Artist")
    }
  }

  @Test
  fun stateShouldCombineAppStateFlows() {
    runTest(testDispatcher) {
      // Given
      val expectedTrack =
        BasicTrackInfo(
          artist = "Artist",
          title = "Title",
          album = "Album",
          path = "path",
          coverUrl = "cover"
        )
      val expectedPosition = PlayingPosition(current = 50, total = 200)
      val expectedPlayerStatus =
        PlayerStatusModel(
          mute = false,
          state = PlayerState.Paused,
          volume = 50
        )

      every { appStateFlow.playingTrack } returns MutableStateFlow(expectedTrack)
      every { appStateFlow.playingPosition } returns MutableStateFlow(expectedPosition)
      every { appStateFlow.playerStatus } returns MutableStateFlow(expectedPlayerStatus)

      // Then
      viewModel.state.test {
        val state = awaitItem()
        assertThat(state.playingTrack).isEqualTo(expectedTrack)
        assertThat(state.playingPosition).isEqualTo(expectedPosition)
        assertThat(state.playingState).isEqualTo(PlayerState.Paused)
      }
    }
  }

  @Test
  fun performPlayPauseShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { controls.send(PlaybackCommand.PlayPause) }
    }
  }

  @Test
  fun performPlayPauseShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.PlayPause) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful action
        expectNoEvents()
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.PlayPause) }
    }
  }

  @Test
  fun performPlayPauseShouldEmitActionFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.PlayPause) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.ActionFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.PlayPause) }
    }
  }

  @Test
  fun performPlayNextShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayNext)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { controls.send(PlaybackCommand.Next) }
    }
  }

  @Test
  fun performPlayNextShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Next) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayNext)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful action
        expectNoEvents()
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Next) }
    }
  }

  @Test
  fun performPlayNextShouldEmitActionFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Next) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayNext)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.ActionFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Next) }
    }
  }

  @Test
  fun performPlayPreviousShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPrevious)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { controls.send(PlaybackCommand.Previous) }
    }
  }

  @Test
  fun performPlayPreviousShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Previous) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPrevious)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful action
        expectNoEvents()
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Previous) }
    }
  }

  @Test
  fun performPlayPreviousShouldEmitActionFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Previous) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPrevious)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.ActionFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Previous) }
    }
  }

  @Test
  fun performStopShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.Stop)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { controls.send(PlaybackCommand.Stop) }
    }
  }

  @Test
  fun performStopShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Stop) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.Stop)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful action
        expectNoEvents()
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Stop) }
    }
  }

  @Test
  fun performStopShouldEmitActionFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.Stop) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.Stop)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.ActionFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Stop) }
    }
  }

  @Test
  fun multipleActionsShouldBehaveCorrectly() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.PlayPause) } returns Unit
      coEvery { controls.send(PlaybackCommand.Next) } returns Unit
      coEvery { controls.send(PlaybackCommand.Previous) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause)
        viewModel.perform(MiniControlAction.PlayNext)
        viewModel.perform(MiniControlAction.PlayPrevious)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful actions
        expectNoEvents()
      }

      // Verify all user actions were called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.PlayPause) }
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Next) }
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Previous) }
    }
  }

  @Test
  fun networkCheckIsPerformedAtStartOfEachOperation() {
    runTest(testDispatcher) {
      // Given - connection starts as true, then becomes false
      coEvery { connectionStateFlow.isConnected } returns true andThen false
      coEvery { controls.send(PlaybackCommand.PlayPause) } returns Unit

      // When & Then - First call should succeed, second should fail
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause) // Should succeed (first call)
        testDispatcher.scheduler.advanceUntilIdle()

        expectNoEvents() // No events on success

        viewModel.perform(MiniControlAction.PlayPause) // Should fail (second call)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.NetworkUnavailable)
      }

      // Verify user action was called only once (for successful call)
      coVerify(exactly = 1) { controls.send(PlaybackCommand.PlayPause) }
    }
  }

  @Test
  fun concurrentActionsShouldHandleNetworkFailuresIndependently() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { controls.send(PlaybackCommand.PlayPause) } throws IOException("Network error")
      coEvery { controls.send(PlaybackCommand.Next) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.perform(MiniControlAction.PlayPause)
        viewModel.perform(MiniControlAction.PlayNext)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should only emit one ActionFailed event (for PlayPause)
        val event = awaitItem()
        assertThat(event).isEqualTo(MiniControlUiMessages.ActionFailed)
        expectNoEvents()
      }

      // Verify both user actions were called
      coVerify(exactly = 1) { controls.send(PlaybackCommand.PlayPause) }
      coVerify(exactly = 1) { controls.send(PlaybackCommand.Next) }
    }
  }
}
