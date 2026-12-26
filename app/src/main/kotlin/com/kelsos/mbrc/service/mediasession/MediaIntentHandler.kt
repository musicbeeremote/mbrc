package com.kelsos.mbrc.service.mediasession

import android.content.Intent
import android.view.KeyEvent
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.playback.VolumeModifyUseCase

class MediaIntentHandler(
  private val controls: PlaybackControls,
  private val volumeModifyUseCase: VolumeModifyUseCase
) {
  private var previousClick: Long = 0

  private fun getKeyEventFromIntent(mediaIntent: Intent?): KeyEvent? {
    val action = mediaIntent?.action

    if (action == Intent.ACTION_MEDIA_BUTTON) {
      val extras = mediaIntent.extras
      return if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        @Suppress("DEPRECATION")
        (extras?.getParcelable(Intent.EXTRA_KEY_EVENT))
      } else {
        extras?.getParcelable(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
      }
    }
    return null
  }

  private fun detectDoubleClick(): Boolean {
    val currentClick = System.currentTimeMillis()
    if (currentClick - previousClick < DOUBLE_CLICK_INTERVAL) {
      return postAction(PlaybackCommand.Next)
    }
    previousClick = currentClick
    return postAction(PlaybackCommand.PlayPause)
  }

  fun handleMediaIntent(mediaIntent: Intent?): Boolean {
    val event = getKeyEventFromIntent(mediaIntent)
    if (event?.action != KeyEvent.ACTION_DOWN) {
      return false
    }

    return when (event.keyCode) {
      KeyEvent.KEYCODE_HEADSETHOOK -> detectDoubleClick()

      KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> postAction(PlaybackCommand.PlayPause)

      KeyEvent.KEYCODE_MEDIA_PLAY -> postAction(PlaybackCommand.Play)

      KeyEvent.KEYCODE_MEDIA_PAUSE -> postAction(PlaybackCommand.Pause)

      KeyEvent.KEYCODE_MEDIA_STOP -> postAction(PlaybackCommand.Stop)

      KeyEvent.KEYCODE_MEDIA_NEXT -> postAction(PlaybackCommand.Next)

      KeyEvent.KEYCODE_MEDIA_PREVIOUS -> postAction(PlaybackCommand.Previous)

      KeyEvent.KEYCODE_VOLUME_UP -> {
        volumeModifyUseCase.tryIncrease()
        true
      }

      KeyEvent.KEYCODE_VOLUME_DOWN -> {
        volumeModifyUseCase.tryDecrease()
        true
      }

      KeyEvent.KEYCODE_VOLUME_MUTE -> {
        volumeModifyUseCase.setMute()
        true
      }

      else -> false
    }
  }

  private fun postAction(action: PlaybackCommand): Boolean {
    controls.enqueue(action)
    return true
  }

  companion object {
    private const val DOUBLE_CLICK_INTERVAL = 350
  }
}
