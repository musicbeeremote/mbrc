package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.state.AppStateFlow
import com.kelsos.mbrc.core.common.state.ClientObservation
import com.kelsos.mbrc.core.common.state.ConnectionStateFlow
import com.kelsos.mbrc.core.common.state.PlayerObservation

internal class LegacyClient(state: AppStateFlow, connection: ConnectionStateFlow) :
  ClientObservation,
  PlayerObservation by state,
  ConnectionStateFlow by connection
