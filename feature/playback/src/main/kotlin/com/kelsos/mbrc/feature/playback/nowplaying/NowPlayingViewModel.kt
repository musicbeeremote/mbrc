package com.kelsos.mbrc.feature.playback.nowplaying

import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.kelsos.mbrc.core.common.catalog.FinalIndex
import com.kelsos.mbrc.core.common.catalog.QueueControls
import com.kelsos.mbrc.core.common.catalog.QueueEntry
import com.kelsos.mbrc.core.common.mvvm.BaseViewModel
import com.kelsos.mbrc.core.common.state.ConnectionStateFlow
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers
import com.kelsos.mbrc.core.data.nowplaying.NowPlaying
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

interface INowPlayingActions {
  fun reload()

  fun reload(showUserMessage: Boolean)

  fun play(position: Int)

  fun removeTrack(position: Int)

  fun moveTrack(from: Int, to: Int)

  fun move()

  fun search(query: String)
}

class NowPlayingActions(
  private val scope: CoroutineScope,
  private val dispatchers: AppCoroutineDispatchers,
  private val repository: NowPlayingRepository,
  private val moveManager: MoveManager,
  private val controls: QueueControls,
  private val connectionStateFlow: ConnectionStateFlow,
  private val emit: suspend (uiMessage: NowPlayingUiMessages) -> Unit
) : INowPlayingActions {
  override fun reload() {
    reload(showUserMessage = true)
  }

  override fun reload(showUserMessage: Boolean) {
    scope.launch(dispatchers.network) {
      if (!connectionStateFlow.isConnected) {
        if (showUserMessage) {
          emit(NowPlayingUiMessages.NetworkUnavailable)
        }
        return@launch
      }
      val result =
        try {
          repository.getRemote()
          if (showUserMessage) NowPlayingUiMessages.RefreshSucceeded else null
        } catch (e: CancellationException) {
          // A newer refresh superseded this one. If this coroutine is still active the shared
          // refresh was cancelled (not our scope), so just dismiss the indicator; otherwise our
          // scope is going away (e.g. screen closed) and the cancellation must propagate.
          if (!isActive) throw e
          if (showUserMessage) NowPlayingUiMessages.RefreshSuperseded else null
        } catch (e: IOException) {
          Timber.e(e)
          if (showUserMessage) NowPlayingUiMessages.RefreshFailed(e) else null
        }

      result?.let { emit(it) }
    }
  }

  override fun play(position: Int) {
    val generation = connectionStateFlow.connectionGeneration
    scope.launch(dispatchers.network) {
      if (!connectionStateFlow.isCurrent(generation)) {
        emit(NowPlayingUiMessages.NetworkUnavailable)
        return@launch
      }
      try {
        controls.play(QueueEntry(position))
      } catch (e: IOException) {
        Timber.e(e)
        emit(NowPlayingUiMessages.PlayFailed)
      }
    }
  }

  override fun removeTrack(position: Int) {
    val generation = connectionStateFlow.connectionGeneration
    scope.launch(dispatchers.network) {
      if (!connectionStateFlow.isConnected) {
        emit(NowPlayingUiMessages.NetworkUnavailable)
        return@launch
      }
      try {
        delay(REMOVE_DELAY_MS)
        if (!connectionStateFlow.isCurrent(generation)) {
          emit(NowPlayingUiMessages.NetworkUnavailable)
          return@launch
        }
        controls.remove(QueueEntry(position))
      } catch (e: IOException) {
        Timber.e(e)
        emit(NowPlayingUiMessages.RemoveFailed)
      }
    }
  }

  private var dragGeneration: Long? = null

  override fun moveTrack(from: Int, to: Int) {
    if (dragGeneration == null) dragGeneration = connectionStateFlow.connectionGeneration
    moveManager.move(from, to)
  }

  override fun move() {
    val generation = dragGeneration ?: connectionStateFlow.connectionGeneration
    dragGeneration = null
    if (connectionStateFlow.isCurrent(generation)) {
      moveManager.commit()
    } else {
      moveManager.reset()
      scope.launch { emit(NowPlayingUiMessages.NetworkUnavailable) }
    }
  }

  override fun search(query: String) {
    val generation = connectionStateFlow.connectionGeneration
    scope.launch(dispatchers.database) {
      val result = repository.searchTrack(query)
      if (result == null || result.position <= 0) {
        emit(NowPlayingUiMessages.SearchNotFound)
        return@launch
      }

      if (!connectionStateFlow.isCurrent(generation)) {
        emit(NowPlayingUiMessages.NetworkUnavailable)
        return@launch
      }

      try {
        controls.play(QueueEntry(result.position - 1))
        emit(NowPlayingUiMessages.SearchSuccess(result.title))
      } catch (e: IOException) {
        Timber.e(e)
        emit(NowPlayingUiMessages.PlayFailed)
      }
    }
  }

  companion object {
    const val REMOVE_DELAY_MS = 400L
  }
}

private const val SUBSCRIPTION_TIMEOUT_MS = 5000L

class NowPlayingViewModel(
  repository: NowPlayingRepository,
  dispatchers: AppCoroutineDispatchers,
  moveManager: MoveManager,
  controls: QueueControls,
  connectionStateFlow: ConnectionStateFlow,
  appState: PlayerObservation
) : BaseViewModel<NowPlayingUiMessages>() {
  val tracks: Flow<PagingData<NowPlaying>> = repository.getAll().cachedIn(viewModelScope)
  val playerState = appState.playerStatus.map { it.state }.distinctUntilChanged()
  val playingTrack = appState.playingTrack
  val connectionState = connectionStateFlow.connection
  val syncProgress: StateFlow<SyncProgress?> = repository.syncProgress()
  val trackCount: StateFlow<Int> = repository.observeCount()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS), 0)

  /**
   * Zero-based index of the playing track in the queue, or `null` when the queue does not hold it
   * (nothing playing yet, or the queue has not synced that far). Duplicates of the same file
   * resolve to the first one, matching how the list highlights them.
   */
  @OptIn(ExperimentalCoroutinesApi::class)
  val playingTrackIndex: StateFlow<Int?> = appState.playingTrack
    .map { it.path }
    .distinctUntilChanged()
    .flatMapLatest { path -> repository.observeIndexOfPath(path) }
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS), null)

  val actions: NowPlayingActions =
    NowPlayingActions(
      scope = viewModelScope,
      dispatchers = dispatchers,
      repository = repository,
      moveManager = moveManager,
      controls = controls,
      connectionStateFlow = connectionStateFlow,
      emit = this::emit
    )

  init {
    viewModelScope.launch(dispatchers.network) {
      connectionState.collect { status ->
        if (status == ConnectionStatus.Connected) actions.reload(showUserMessage = false)
      }
    }
    moveManager.onMoveCommit { originalPosition, finalPosition ->
      val generation = connectionStateFlow.connectionGeneration
      viewModelScope.launch(dispatchers.network) {
        try {
          if (!connectionStateFlow.isCurrent(generation)) {
            emit(NowPlayingUiMessages.NetworkUnavailable)
            return@launch
          }
          val entry = QueueEntry(originalPosition)
          val destination = FinalIndex(finalPosition)
          controls.move(entry, destination)
          if (connectionStateFlow.isCurrent(generation)) {
            repository.move(entry.position, destination.position)
          }
        } catch (e: IOException) {
          Timber.e(e)
          emit(NowPlayingUiMessages.MoveFailed)
        }
      }
    }
  }
}

internal fun ConnectionStateFlow.isCurrent(generation: Long): Boolean =
  isConnected && connectionGeneration == generation
