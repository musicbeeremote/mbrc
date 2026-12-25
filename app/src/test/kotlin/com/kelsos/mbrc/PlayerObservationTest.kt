package com.kelsos.mbrc

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.AppStatePublisher
import com.kelsos.mbrc.core.common.state.BasicTrackInfo
import com.kelsos.mbrc.core.common.state.ClientObservation
import com.kelsos.mbrc.core.common.state.ConnectionStatePublisher
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.networking.ClientConnectionManager
import com.kelsos.mbrc.core.networking.client.MessageQueue
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class PlayerObservationTest {
  @Test
  fun `two player collectors share the publishers without starting transport`() = runTest {
    val guards = module {
      single<ClientConnectionManager> { error("Observation started a connection manager") }
      single<MessageQueue> { error("Observation requested a command queue") }
    }
    val application = koinApplication { modules(appModule, guards) }
    try {
      val koin = application.koin
      val player = koin.get<PlayerObservation>()
      val client = koin.get<ClientObservation>()
      val state = koin.get<AppStatePublisher>()
      assertThat(player).isSameInstanceAs(client)
      val status = koin.get<ConnectionStatePublisher>()
      assertThat(client.connection).isSameInstanceAs(status.connection)
      assertThat(player.playerStatus).isSameInstanceAs(state.playerStatus)
      assertThat(player.playingPosition).isSameInstanceAs(state.playingPosition)
      assertThat(player.playingTrackRating).isSameInstanceAs(state.playingTrackRating)
      assertThat(player.playingTrackDetails).isSameInstanceAs(state.playingTrackDetails)
      player.playingTrack.test outer@{
        assertThat(awaitItem().title).isEmpty()
        client.playingTrack.test {
          assertThat(awaitItem().title).isEmpty()
          state.updatePlayingTrack(BasicTrackInfo(title = "Shared"))
          assertThat(awaitItem().title).isEqualTo("Shared")
          assertThat(this@outer.awaitItem().title).isEqualTo("Shared")
        }
      }
    } finally {
      application.close()
    }
  }
}
