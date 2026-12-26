package com.kelsos.mbrc.core.common.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Interface for observing connection state.
 */
interface ConnectionStateFlow {
  val connection: StateFlow<ConnectionStatus>
  val isConnected: Boolean
  val connectionGeneration: Long
}

/**
 * Interface for publishing connection state updates.
 */
interface ConnectionStatePublisher : ConnectionStateFlow {
  fun updateConnection(connection: ConnectionStatus)
}

/**
 * Default implementation of connection state management.
 */
class ConnectionState : ConnectionStatePublisher {
  private val _connection = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Offline)

  override val connection: StateFlow<ConnectionStatus> = _connection.asStateFlow()

  override val isConnected: Boolean
    get() = _connection.value is ConnectionStatus.Connected

  @Volatile
  override var connectionGeneration: Long = 0
    private set

  @Synchronized
  override fun updateConnection(connection: ConnectionStatus) {
    if (!isConnected && connection is ConnectionStatus.Connected) connectionGeneration++
    _connection.value = connection
  }
}
