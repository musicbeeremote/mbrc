package com.kelsos.mbrc.feature.playback.player

import androidx.compose.runtime.Stable
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.playback.VolumeModifyUseCase
import com.kelsos.mbrc.core.common.state.LfmRating
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Stable because every member is a function reference assigned once and the instance outlives the
 * composition. Without the annotation Compose falls back to a runtime stability check that the
 * implementation fails, which stops the whole player subtree from ever skipping recomposition.
 */
@Stable
interface IPlayerActions {
  val playPause: () -> Unit
  val previous: () -> Unit
  val next: () -> Unit
  val stop: () -> Unit
  val shuffle: () -> Unit
  val repeat: () -> Unit
  val mute: () -> Unit
  val changeVolume: (Int) -> Unit
  val seek: (Int) -> Unit
  val toggleFavorite: (isFavorite: Boolean, isBanned: Boolean) -> Unit
  val toggleBan: (isBanned: Boolean, isFavorite: Boolean) -> Unit
  val toggleScrobbling: () -> Unit
}

class PlayerActions(
  private val controls: PlaybackControls,
  private val scope: CoroutineScope,
  progressRelay: MutableSharedFlow<Int>,
  volume: VolumeModifyUseCase
) : IPlayerActions {

  override val playPause = action(PlaybackCommand.PlayPause)
  override val previous = action(PlaybackCommand.Previous)
  override val next = action(PlaybackCommand.Next)
  override val stop = action(PlaybackCommand.Stop)
  override val shuffle = action(PlaybackCommand.ToggleShuffle)
  override val repeat = action(PlaybackCommand.ToggleRepeat)
  override val toggleScrobbling = action(PlaybackCommand.ToggleScrobbling)

  override val mute: () -> Unit = { volume.setMute() }
  override val changeVolume: (Int) -> Unit = volume::setVolume
  override val seek: (Int) -> Unit = { position ->
    scope.launch { progressRelay.emit(position) }
  }

  override val toggleFavorite: (Boolean, Boolean) -> Unit = { loved, banned ->
    toggleFeedback(loved, banned, LfmRating.Loved)
  }

  override val toggleBan: (Boolean, Boolean) -> Unit = { banned, loved ->
    toggleFeedback(loved, banned, LfmRating.Banned)
  }

  private fun action(command: PlaybackCommand): () -> Unit = {
    scope.launch { controls.send(command) }
  }

  private fun toggleFeedback(loved: Boolean, banned: Boolean, mark: LfmRating) {
    val current = when {
      loved -> LfmRating.Loved
      banned -> LfmRating.Banned
      else -> LfmRating.Normal
    }
    val target = if (current == mark) LfmRating.Normal else mark
    scope.launch { controls.setFeedback(current, target) }
  }
}
