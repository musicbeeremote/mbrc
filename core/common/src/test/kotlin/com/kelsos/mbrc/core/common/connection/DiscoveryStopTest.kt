package com.kelsos.mbrc.core.common.connection

import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.data.ConnectionSettings
import org.junit.Test

class DiscoveryStopTest {
  @Test(expected = IllegalArgumentException::class)
  fun emptyDiscoveryCannotBeComplete() {
    DiscoveryStop.Complete(emptyList())
  }

  @Test
  fun discoverySnapshotsUniqueEndpointsInOrder() {
    val first = ConnectionSettings.default().copy(address = "192.168.1.1")
    val otherPort = first.copy(port = first.port + 1)
    val otherHost = first.copy(address = "192.168.1.2")
    val replies = mutableListOf(first, otherPort, first.copy(name = "duplicate"), otherHost)
    val result = DiscoveryStop.Complete(replies)
    replies.clear()

    assertThat(result.first).isEqualTo(first)
    assertThat(result.settings).containsExactly(first, otherPort, otherHost).inOrder()
  }
}
