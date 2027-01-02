package com.kelsos.mbrc.core.networking.client

import com.kelsos.mbrc.core.common.client.DroppedCommandNotice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class DroppedCommandNoticeImpl : DroppedCommandNotice {
  private val state = MutableStateFlow(0)

  override val pending: StateFlow<Int> = state.asStateFlow()

  override fun record(count: Int) {
    if (count <= 0) {
      return
    }
    state.update { it + count }
  }

  override fun acknowledge() {
    state.value = 0
  }
}
