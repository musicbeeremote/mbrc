package com.kelsos.mbrc.core.common.connection

/**
 * Information about the current reconnection cycle.
 * Used to display progress in the UI during connection attempts.
 */
data class ConnectionCycleInfo(val cycle: Int, val maxCycles: Int)

interface ClientConnectionUseCase {
  /**
   * Makes one connection attempt and reports whether it succeeded. Retrying a failure is the
   * caller's decision, so that only one layer ever schedules attempts.
   */
  suspend fun connect(reset: Boolean = false, cycleInfo: ConnectionCycleInfo? = null): Boolean

  fun disconnect()
}
