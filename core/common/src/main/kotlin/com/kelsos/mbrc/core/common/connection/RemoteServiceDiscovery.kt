package com.kelsos.mbrc.core.common.connection

fun interface RemoteServiceDiscovery {
  suspend fun discover(): DiscoveryStop
}
