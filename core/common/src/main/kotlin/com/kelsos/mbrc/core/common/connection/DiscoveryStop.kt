package com.kelsos.mbrc.core.common.connection

import com.kelsos.mbrc.core.common.data.ConnectionSettings

sealed interface DiscoveryStop {
  object NoWifi : DiscoveryStop

  object Unreachable : DiscoveryStop

  object NotFound : DiscoveryStop

  /**
   * Local network access has not been granted, so no scan is possible. Distinct from [NotFound]:
   * nothing was searched, and reporting "no hosts found" would blame the network for a permission
   * the user can grant.
   */
  object LocalNetworkDenied : DiscoveryStop

  /** Keep the first announcement for each endpoint in discovery order. */
  class Complete(settings: List<ConnectionSettings>) : DiscoveryStop {
    val settings = settings.distinctBy { it.address to it.port }

    init {
      require(this.settings.isNotEmpty()) { "Complete requires at least one connection" }
    }

    /** First host found, used by single-host callers (e.g. auto-connect). */
    val first: ConnectionSettings get() = settings.first()
  }
}
