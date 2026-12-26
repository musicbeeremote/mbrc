package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.state.ShuffleMode
import com.kelsos.mbrc.core.common.state.StarRating
import com.kelsos.mbrc.core.networking.protocol.actions.UserAction
import com.kelsos.mbrc.core.networking.protocol.base.Protocol
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCase
import com.kelsos.mbrc.core.networking.protocol.usecases.performUserAction

fun interface PlaybackActionProvider {
  fun get(): UserActionUseCase
}

class LegacyPlaybackControls(provider: PlaybackActionProvider) : PlaybackControls {
  private val actions by lazy(provider::get)

  override suspend fun send(command: PlaybackCommand) {
    actions.perform(command.toAction())
  }

  override fun enqueue(command: PlaybackCommand) {
    actions.tryPerform(command.toAction())
  }

  override suspend fun seek(positionMs: Long) {
    actions.performUserAction(Protocol.NowPlayingPosition, positionMs)
  }

  override suspend fun setShuffle(mode: ShuffleMode) {
    actions.performUserAction(Protocol.PlayerShuffle, mode.mode)
  }

  override suspend fun requestRating() {
    actions.perform(UserAction.create(Protocol.NowPlayingRating))
  }

  override suspend fun rate(rating: StarRating) {
    val payload = when (rating) {
      StarRating.Unrated -> ""
      StarRating.Bomb -> 0f
      is StarRating.Stars -> rating.value
    }
    actions.performUserAction(Protocol.NowPlayingRating, payload)
  }

  override suspend fun setFeedback(current: LfmRating, target: LfmRating) {
    if (current == target) return
    // V4 must clear the old mark before switching between love and ban.
    if (current != LfmRating.Normal) {
      actions.perform(UserAction.toggle(Protocol.NowPlayingLfmRating))
    }
    if (target != LfmRating.Normal) {
      actions.performUserAction(Protocol.NowPlayingLfmRating, target.toActionString())
    }
  }

  private fun PlaybackCommand.toAction(): UserAction = when (this) {
    PlaybackCommand.Play -> UserAction.create(Protocol.PlayerPlay)
    PlaybackCommand.Pause -> UserAction.create(Protocol.PlayerPause)
    PlaybackCommand.PlayPause -> UserAction.create(Protocol.PlayerPlayPause)
    PlaybackCommand.Stop -> UserAction.create(Protocol.PlayerStop)
    PlaybackCommand.Next -> UserAction.create(Protocol.PlayerNext)
    PlaybackCommand.Previous -> UserAction.create(Protocol.PlayerPrevious)
    PlaybackCommand.ToggleRepeat -> UserAction.toggle(Protocol.PlayerRepeat)
    PlaybackCommand.ToggleShuffle -> UserAction.toggle(Protocol.PlayerShuffle)
    PlaybackCommand.ToggleScrobbling -> UserAction.toggle(Protocol.PlayerScrobble)
  }
}
