package com.kelsos.mbrc.core.common.playback

interface VolumeModifyUseCase {
  suspend fun reduceVolume()

  fun tryIncrease()

  fun tryDecrease()

  fun setVolume(volume: Int)

  /** A null value toggles mute on the desktop. */
  fun setMute(muted: Boolean? = null)
}
