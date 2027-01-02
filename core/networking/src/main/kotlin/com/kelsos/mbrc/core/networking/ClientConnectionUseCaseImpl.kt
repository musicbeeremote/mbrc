package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.connection.ClientConnectionManager
import com.kelsos.mbrc.core.common.connection.ClientConnectionUseCase
import com.kelsos.mbrc.core.common.connection.ConnectionCycleInfo
import com.kelsos.mbrc.core.networking.client.PendingCommandBuffer

class ClientConnectionUseCaseImpl(
  private val connectionManager: ClientConnectionManager,
  private val pendingCommands: PendingCommandBuffer
) : ClientConnectionUseCase {
  override suspend fun connect(reset: Boolean, cycleInfo: ConnectionCycleInfo?): Boolean {
    if (reset) {
      connectionManager.stop()
    }
    return connectionManager.connect(cycleInfo)
  }

  override fun disconnect() {
    // Deliberately leaving: buffered commands belong to the session the user just ended, and must
    // not fire against the next one. A reconnect goes through connect(), which keeps them.
    pendingCommands.clear()
    connectionManager.stop()
  }
}
