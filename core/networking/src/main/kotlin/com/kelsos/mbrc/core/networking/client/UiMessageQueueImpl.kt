package com.kelsos.mbrc.core.networking.client

import com.kelsos.mbrc.core.common.client.UiMessage
import com.kelsos.mbrc.core.common.client.UiMessageQueue
import kotlinx.coroutines.flow.MutableSharedFlow

class UiMessageQueueImpl : UiMessageQueue {
  override val messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = EXTRA_BUFFER_CAPACITY)

  companion object {
    private const val EXTRA_BUFFER_CAPACITY = 20
  }
}
