package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.state.PlayerStatusModel
import com.kelsos.mbrc.core.common.state.TrackRating
import com.kelsos.mbrc.core.common.test.testDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

abstract class PlaybackContract {
  interface Session {
    val connection: StateFlow<ConnectionStatus>
    val player: StateFlow<PlayerStatusModel>
    val feedback: StateFlow<TrackRating>

    suspend fun connect()
    suspend fun refuse()
    suspend fun startPlaying()
    suspend fun publishBomb()
    suspend fun clearRating()
    suspend fun pause()
    suspend fun acknowledgePause()
    suspend fun verifyComplete()
  }

  abstract fun TestScope.openSession(): Session

  @Test
  fun `one pause intent waits for the server and pauses once`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    assertThat(session.connection.value).isEqualTo(ConnectionStatus.Connected)
    session.player.test {
      awaitItem()
      session.startPlaying()
      val playing = awaitItem()
      assertThat(playing.state).isEqualTo(PlayerState.Playing)
      assertThat(playing.volume).isEqualTo(40)
      session.pause()
      expectNoEvents()
      session.acknowledgePause()
      assertThat(awaitItem().state).isEqualTo(PlayerState.Paused)
      session.verifyComplete()
      expectNoEvents()
    }
  }

  @Test
  fun `a bomb and a cleared rating remain distinct`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    session.startPlaying()
    session.feedback.test {
      awaitItem()
      session.publishBomb()
      assertThat(awaitItem().isBomb()).isTrue()
      session.clearRating()
      assertThat(awaitItem().isUnrated()).isTrue()
      session.verifyComplete()
      expectNoEvents()
    }
  }

  @Test
  fun `refusal leaves the client offline and ignores playback events`() = runTest(testDispatcher) {
    val session = openSession()
    session.connection.test {
      assertThat(awaitItem()).isEqualTo(ConnectionStatus.Offline)
      session.refuse()
      session.startPlaying()
      assertThat(session.player.value.state).isNotEqualTo(PlayerState.Playing)
      session.verifyComplete()
      expectNoEvents()
    }
  }
}
