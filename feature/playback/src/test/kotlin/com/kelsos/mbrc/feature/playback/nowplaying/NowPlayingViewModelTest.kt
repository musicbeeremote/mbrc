package com.kelsos.mbrc.feature.playback.nowplaying

import androidx.paging.PagingData
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.catalog.QueueControls
import com.kelsos.mbrc.core.common.state.BasicTrackInfo
import com.kelsos.mbrc.core.common.state.ConnectionState
import com.kelsos.mbrc.core.common.state.ConnectionStateFlow
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.common.state.TrackInfo
import com.kelsos.mbrc.core.common.test.testDispatcher
import com.kelsos.mbrc.core.common.test.testDispatcherModule
import com.kelsos.mbrc.core.data.nowplaying.NowPlaying
import com.kelsos.mbrc.core.data.nowplaying.SearchResult
import com.kelsos.mbrc.core.networking.LegacyQueueControls
import com.kelsos.mbrc.core.networking.protocol.SelfMutationConfig
import com.kelsos.mbrc.core.networking.protocol.SelfMutationTracker
import com.kelsos.mbrc.core.networking.protocol.actions.UserAction
import com.kelsos.mbrc.core.networking.protocol.base.Protocol
import com.kelsos.mbrc.core.networking.protocol.payloads.NowPlayingMoveRequest
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
class NowPlayingViewModelTest : KoinTest {
  private val testModule =
    module {
      single<NowPlayingRepository> { mockk(relaxed = true) }
      single<MoveManager> { mockk(relaxed = true) }
      single<QueueControls> { LegacyQueueControls(get(), get()) }
      single<UserActionUseCase> { mockk(relaxed = true) }
      single<ConnectionStateFlow> { mockk(relaxed = true) }
      single<PlayerObservation> { mockk(relaxed = true) }
      single { SelfMutationTracker({ 0L }, SelfMutationConfig(), get()) }
      singleOf(::NowPlayingViewModel)
    }

  private val viewModel: NowPlayingViewModel by inject()
  private val repository: NowPlayingRepository by inject()
  private val moveManager: MoveManager by inject()
  private val userActionUseCase: UserActionUseCase by inject()
  private val connectionStateFlow: ConnectionStateFlow by inject()
  private val appStateFlow: PlayerObservation by inject()

  @Before
  fun setUp() {
    startKoin {
      modules(listOf(testModule, testDispatcherModule))
    }

    every { repository.getAll() } returns flowOf(PagingData.empty())
    every { appStateFlow.playingTrack } returns MutableStateFlow<TrackInfo>(BasicTrackInfo())
    every { connectionStateFlow.connection } returns MutableStateFlow(ConnectionStatus.Connected)
    coEvery { connectionStateFlow.isConnected } returns true
  }

  @After
  fun tearDown() {
    stopKoin()
  }

  @Test
  fun openQueueRefreshesWhenTheConnectionBecomesReady() = runTest(testDispatcher) {
    val state = ConnectionState()
    every { connectionStateFlow.connection } returns state.connection
    every { connectionStateFlow.isConnected } answers { state.isConnected }
    assertThat(viewModel.connectionState.value).isEqualTo(ConnectionStatus.Offline)
    testScheduler.runCurrent()
    coVerify(exactly = 0) { repository.getRemote() }

    repeat(2) {
      state.updateConnection(ConnectionStatus.Authenticating)
      testScheduler.runCurrent()
      state.updateConnection(ConnectionStatus.Connected)
      testScheduler.runCurrent()
      state.updateConnection(ConnectionStatus.Offline)
      testScheduler.runCurrent()
    }

    coVerify(exactly = 2) { repository.getRemote() }
    coVerify(exactly = 0) { userActionUseCase.perform(any()) }
  }

  @Test
  fun reloadShouldEmitNetworkUnavailableWhenNotConnectedAndShowUserMessageTrue() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }

      // Verify repository is not called when not connected
      coVerify(exactly = 0) { repository.getRemote() }
    }
  }

  @Test
  fun reloadShouldNotEmitWhenNotConnectedAndShowUserMessageFalse() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = false)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events
        expectNoEvents()
      }

      // Verify repository is not called when not connected
      coVerify(exactly = 0) { repository.getRemote() }
    }
  }

  @Test
  fun reloadShouldEmitRefreshSuccessWhenConnectedAndRepositorySucceedsAndShowUserMessageTrue() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.RefreshSucceeded)
      }

      // Verify repository was called (once from init, once from test)
      coVerify(exactly = 2) { repository.getRemote() }
    }
  }

  @Test
  fun reloadShouldNotEmitWhenConnectedAndRepositorySucceedsAndShowUserMessageFalse() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = false)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on success when showUserMessage is false
        expectNoEvents()
      }

      // Verify repository was called (once from init, once from test)
      coVerify(exactly = 2) { repository.getRemote() }
    }
  }

  @Test
  fun reloadShouldEmitRefreshFailedWhenConnectedButRepositoryThrowsAndShowUserMessageTrue() {
    runTest(testDispatcher) {
      // Given
      val ioException = IOException("Network error")
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } throws ioException

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isInstanceOf(NowPlayingUiMessages.RefreshFailed::class.java)
        assertThat((event as NowPlayingUiMessages.RefreshFailed).throwable).isEqualTo(ioException)
      }

      // Verify repository was called (once from init, once from test)
      coVerify(exactly = 2) { repository.getRemote() }
    }
  }

  @Test
  fun reloadShouldEmitRefreshSupersededWhenRefreshIsCancelledByANewerOne() {
    runTest(testDispatcher) {
      // Given — the shared single-flight refresh in the repository is cancelled because a newer
      // trigger (broadcast or another pull) superseded it; getRemote surfaces a CancellationException
      // while this view-model coroutine itself stays active.
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } throws
        CancellationException("superseded by a newer refresh")

      // When & Then — must end the pull-to-refresh indicator without reporting success or failure.
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.RefreshSuperseded)
      }
    }
  }

  @Test
  fun reloadShouldNotEmitWhenConnectedButRepositoryThrowsIOExceptionAndShowUserMessageFalse() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = false)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on failure when showUserMessage is false
        expectNoEvents()
      }

      // Verify repository was called (once from init, once from test)
      coVerify(exactly = 2) { repository.getRemote() }
    }
  }

  @Test
  fun reloadWithoutParameterShouldDefaultToShowUserMessageTrue() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload()
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.RefreshSucceeded)
      }

      // Verify repository was called (once from init, once from test)
      coVerify(exactly = 2) { repository.getRemote() }
    }
  }

  @Test
  fun networkCheckIsPerformedAtStartOfOperation() {
    runTest(testDispatcher) {
      // Given - init consumes first true, then true for first test call, false for second
      coEvery { connectionStateFlow.isConnected } returns true andThen true andThen false
      coEvery { repository.getRemote() } returns Unit

      // When & Then - First call should succeed, second should fail
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true) // Should succeed (first call)
        testDispatcher.scheduler.advanceUntilIdle()

        val firstEvent = awaitItem()
        assertThat(firstEvent).isEqualTo(NowPlayingUiMessages.RefreshSucceeded)

        viewModel.actions.reload(showUserMessage = true) // Should fail (second call)
        testDispatcher.scheduler.advanceUntilIdle()

        val secondEvent = awaitItem()
        assertThat(secondEvent).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }
    }
  }

  @Test
  fun tracksShouldReturnRepositoryPagingData() {
    // Given
    val mockPagingData = PagingData.empty<NowPlaying>()
    every { repository.getAll() } returns flowOf(mockPagingData)

    // Then
    assertThat(viewModel.tracks).isNotNull()
    // Note: PagingData testing requires more setup, this verifies the flow is accessible
  }

  @Test
  fun playingTrackShouldReturnAppStatePlayingTrack() {
    // Given
    val mockPlayingTrack: TrackInfo = BasicTrackInfo(path = "test/path")
    every { appStateFlow.playingTrack } returns MutableStateFlow(mockPlayingTrack)

    // Then
    assertThat(viewModel.playingTrack).isNotNull()
    // Note: Flow testing requires more setup, this verifies the flow is accessible
  }

  @Test
  fun multipleReloadCallsWithDifferentParametersShouldBehaveCorrectly() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { repository.getRemote() } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.reload(showUserMessage = true)
        viewModel.actions.reload(showUserMessage = false)
        testDispatcher.scheduler.advanceUntilIdle()

        // Only the first call should emit an event
        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.RefreshSucceeded)
        expectNoEvents()
      }

      // Verify repository was called three times (once from init, twice from test)
      coVerify(exactly = 3) { repository.getRemote() }
    }
  }

  @Test
  fun playShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.play(4)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { userActionUseCase.perform(any()) }
    }
  }

  @Test
  fun playShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { userActionUseCase.perform(any()) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.play(4)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful play
        expectNoEvents()
      }

      // Verify user action was called with correct parameters
      coVerify(exactly = 1) {
        userActionUseCase.perform(UserAction(Protocol.NowPlayingListPlay, 5))
      }
    }
  }

  @Test
  fun playShouldEmitPlayFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { userActionUseCase.perform(any()) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.actions.play(4)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.PlayFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) {
        userActionUseCase.perform(UserAction(Protocol.NowPlayingListPlay, 5))
      }
    }
  }

  @Test
  fun removeTrackShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.removeTrack(3)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }

      // Verify user action is not called when not connected
      coVerify(exactly = 0) { userActionUseCase.perform(any()) }
    }
  }

  @Test
  fun removeTrackShouldNotEmitWhenConnectedAndUserActionSucceeds() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { userActionUseCase.perform(any()) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.removeTrack(3)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful remove
        expectNoEvents()
      }

      // Verify user action was called with correct parameters
      coVerify(exactly = 1) {
        userActionUseCase.perform(UserAction(Protocol.NowPlayingListRemove, 3))
      }
    }
  }

  @Test
  fun removeTrackShouldEmitRemoveFailedWhenConnectedButUserActionThrowsIOException() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { userActionUseCase.perform(any()) } throws IOException("Network error")

      // When & Then
      viewModel.events.test {
        viewModel.actions.removeTrack(3)
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.RemoveFailed)
      }

      // Verify user action was called
      coVerify(exactly = 1) {
        userActionUseCase.perform(UserAction(Protocol.NowPlayingListRemove, 3))
      }
    }
  }

  @Test
  fun searchShouldCallPlayAndEmitSuccessWhenTrackFound() {
    runTest(testDispatcher) {
      // Given
      val query = "test song"
      val foundPosition = 10
      val trackTitle = "Test Song Title"
      coEvery { repository.searchTrack(query) } returns SearchResult(foundPosition, trackTitle)
      coEvery { connectionStateFlow.isConnected } returns true
      coEvery { userActionUseCase.perform(any()) } returns Unit

      // When & Then
      viewModel.events.test {
        viewModel.actions.search(query)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should emit SearchSuccess with track title
        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.SearchSuccess(trackTitle))
      }

      // Verify repository search was called
      coVerify(exactly = 1) { repository.searchTrack(query) }
      // Verify play was called with found position
      coVerify(exactly = 1) {
        userActionUseCase.perform(UserAction(Protocol.NowPlayingListPlay, foundPosition))
      }
    }
  }

  @Test
  fun searchShouldEmitNotFoundWhenNoTrackMatches() {
    runTest(testDispatcher) {
      // Given
      val query = "nonexistent song"
      coEvery { repository.searchTrack(query) } returns null

      // When & Then
      viewModel.events.test {
        viewModel.actions.search(query)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should emit SearchNotFound
        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.SearchNotFound)
      }

      // Verify repository search was called
      coVerify(exactly = 1) { repository.searchTrack(query) }
      // Verify play was not called
      coVerify(exactly = 0) { userActionUseCase.perform(any()) }
    }
  }

  @Test
  fun searchShouldEmitNetworkUnavailableWhenTrackFoundButNotConnected() {
    runTest(testDispatcher) {
      // Given
      val query = "test song"
      val foundPosition = 10
      val trackTitle = "Test Song Title"
      coEvery { repository.searchTrack(query) } returns SearchResult(foundPosition, trackTitle)
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.search(query)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should emit NetworkUnavailable only (search aborts when not connected)
        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }

      // Verify repository search was called
      coVerify(exactly = 1) { repository.searchTrack(query) }
      // Verify user action is not called when not connected
      coVerify(exactly = 0) { userActionUseCase.perform(any()) }
    }
  }

  @Test
  fun moveTrackShouldAllowLocalMovement() {
    runTest(testDispatcher) {
      // Given - moveTrack should work regardless of connection
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.moveTrack(from = 2, to = 5)
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events since this is just local UI update
        expectNoEvents()
      }

      // Verify moveManager.move was called
      coVerify(exactly = 1) { moveManager.move(2, 5) }
    }
  }

  @Test
  fun moveShouldEmitNetworkUnavailableWhenNotConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns false

      // When & Then
      viewModel.events.test {
        viewModel.actions.move()
        testDispatcher.scheduler.advanceUntilIdle()

        val event = awaitItem()
        assertThat(event).isEqualTo(NowPlayingUiMessages.NetworkUnavailable)
      }

      // Verify moveManager.commit is not called when not connected
      coVerify(exactly = 0) { moveManager.commit() }
    }
  }

  @Test
  fun moveShouldCommitWhenConnected() {
    runTest(testDispatcher) {
      // Given
      coEvery { connectionStateFlow.isConnected } returns true

      // When & Then
      viewModel.events.test {
        viewModel.actions.move()
        testDispatcher.scheduler.advanceUntilIdle()

        // Should not emit any events on successful commit
        expectNoEvents()
      }

      // Verify moveManager.commit was called
      coVerify(exactly = 1) { moveManager.commit() }
    }
  }

  @Test
  fun multipleMoveTrackCallsBatchIntoASingleNetworkMessageOnCommit() {
    runTest(testDispatcher) {
      // Given — a real MoveManagerImpl batches every per-row swap during the drag
      // and submits one (originalPosition, finalPosition) tuple on commit().
      val realMoveManager = MoveManagerImpl()
      val realModule = module {
        single<NowPlayingRepository> { mockk(relaxed = true) }
        single<MoveManager> { realMoveManager }
        single<QueueControls> { LegacyQueueControls(get(), get()) }
        single<UserActionUseCase> { mockk(relaxed = true) }
        single<ConnectionStateFlow> {
          ConnectionState().apply { updateConnection(ConnectionStatus.Connected) }
        }
        single<PlayerObservation> { mockk(relaxed = true) }
        single { SelfMutationTracker({ 0L }, SelfMutationConfig(), get()) }
        singleOf(::NowPlayingViewModel)
      }

      stopKoin()
      startKoin { modules(listOf(realModule, testDispatcherModule)) }

      val realRepository: NowPlayingRepository by inject()
      val realUserAction: UserActionUseCase by inject()
      val realAppState: PlayerObservation by inject()
      val realViewModel: NowPlayingViewModel by inject()

      every { realRepository.getAll() } returns flowOf(PagingData.empty())
      every { realAppState.playingTrack } returns MutableStateFlow<TrackInfo>(BasicTrackInfo())
      coEvery { realUserAction.perform(any()) } returns Unit
      coEvery { realRepository.move(any(), any()) } returns Unit

      // When — simulate a drag through several intermediate positions
      realViewModel.actions.moveTrack(from = 10, to = 9)
      realViewModel.actions.moveTrack(from = 9, to = 8)
      realViewModel.actions.moveTrack(from = 8, to = 7)
      realViewModel.actions.moveTrack(from = 7, to = 6)
      realViewModel.actions.move()
      testDispatcher.scheduler.advanceUntilIdle()

      // Then — exactly one network call carrying (originalPosition=10, finalPosition=6).
      coVerify(exactly = 1) {
        realUserAction.perform(
          UserAction(Protocol.NowPlayingListMove, NowPlayingMoveRequest(10, 6))
        )
      }
      // And exactly one local DB swap.
      coVerify(exactly = 1) { realRepository.move(11, 7) }
    }
  }

  @Test
  fun playingTrackIndexLooksUpTheQueueIndexOfThePlayingTrack() {
    runTest(testDispatcher) {
      val playingTrack = MutableStateFlow<TrackInfo>(BasicTrackInfo(path = "/a.mp3"))
      every { appStateFlow.playingTrack } returns playingTrack
      every { repository.observeIndexOfPath("/a.mp3") } returns flowOf(4)
      every { repository.observeIndexOfPath("/b.mp3") } returns flowOf(9)

      viewModel.playingTrackIndex.test {
        assertThat(awaitItem()).isEqualTo(4)

        // A track change re-runs the lookup rather than leaving a stale index behind.
        playingTrack.value = BasicTrackInfo(path = "/b.mp3")

        assertThat(awaitItem()).isEqualTo(9)
        cancelAndIgnoreRemainingEvents()
      }
    }
  }

  @Test
  fun reconnectDuringRemovalDoesNotSubmitStaleIndex() = runTest(testDispatcher) {
    val state = ConnectionState()
    state.updateConnection(ConnectionStatus.Connected)
    every { connectionStateFlow.connectionGeneration } answers { state.connectionGeneration }
    every { connectionStateFlow.isConnected } answers { state.isConnected }
    viewModel.actions.removeTrack(3)
    testScheduler.runCurrent()
    state.updateConnection(ConnectionStatus.Offline)
    state.updateConnection(ConnectionStatus.Connected)
    testScheduler.advanceUntilIdle()
    coVerify(exactly = 0) { userActionUseCase.perform(any()) }
  }

  @Test
  fun reconnectDuringDragDiscardsOldPositions() = runTest(testDispatcher) {
    every { connectionStateFlow.connectionGeneration } returns 1L
    viewModel.actions.moveTrack(2, 5)
    every { connectionStateFlow.connectionGeneration } returns 2L
    viewModel.actions.move()
    testScheduler.advanceUntilIdle()
    coVerify(exactly = 0) { moveManager.commit() }
    coVerify(exactly = 1) { moveManager.reset() }
  }

  @Test
  fun reconnectDuringSearchDiscardsResult() = runTest(testDispatcher) {
    var generation = 1L
    every { connectionStateFlow.connectionGeneration } answers { generation }
    coEvery { repository.searchTrack("song") } answers {
      generation++
      SearchResult(position = 1, title = "Song")
    }
    viewModel.actions.search("song")
    testScheduler.advanceUntilIdle()
    coVerify(exactly = 0) { userActionUseCase.perform(any()) }
  }
}
