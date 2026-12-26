package com.kelsos.mbrc.core.common.playback

import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.state.ShuffleMode
import com.kelsos.mbrc.core.common.state.StarRating

enum class PlaybackCommand {
  Play,
  Pause,
  PlayPause,
  Stop,
  Next,
  Previous,
  ToggleRepeat,
  ToggleShuffle,
  ToggleScrobbling
}

interface PlaybackControls {
  suspend fun send(command: PlaybackCommand)
  fun enqueue(command: PlaybackCommand)
  suspend fun seek(positionMs: Long)
  suspend fun setShuffle(mode: ShuffleMode)
  suspend fun requestRating()
  suspend fun rate(rating: StarRating)
  suspend fun setFeedback(current: LfmRating, target: LfmRating)
}
