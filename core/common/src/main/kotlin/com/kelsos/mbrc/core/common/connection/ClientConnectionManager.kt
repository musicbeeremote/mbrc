package com.kelsos.mbrc.core.common.connection

import com.kelsos.mbrc.core.common.state.ConnectionStatus

interface ClientConnectionManager {
  /**
   * Makes one connection attempt without waiting for it. Used by callers that have no coroutine to
   * suspend in, such as the service starting up.
   */
  fun start(cycleInfo: ConnectionCycleInfo? = null)

  /**
   * Makes one connection attempt and reports whether it reached [ConnectionStatus.Connected].
   *
   * Exactly one attempt: retrying is the retry driver's job, and having both layers retry meant
   * each restart cancelled the attempt already in flight.
   */
  suspend fun connect(cycleInfo: ConnectionCycleInfo? = null): Boolean

  fun stop()
}
