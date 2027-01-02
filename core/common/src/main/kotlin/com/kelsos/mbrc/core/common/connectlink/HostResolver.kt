package com.kelsos.mbrc.core.common.connectlink

fun interface HostResolver {
  suspend fun firstReachable(link: ConnectLink): String?
}
