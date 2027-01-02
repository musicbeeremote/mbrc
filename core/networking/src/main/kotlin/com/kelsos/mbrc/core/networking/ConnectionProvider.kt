package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.connection.DiscoveryStop

/**
 * Extended connection provider that includes discovery functionality.
 * Supplies a saved connection or discovers a host.
 */
interface ConnectionProvider : DefaultConnectionProvider {
  /**
   * Attempts to discover a MusicBee server on the network.
   * @return DiscoveryStop indicating the result of discovery
   */
  suspend fun discover(): DiscoveryStop
}
