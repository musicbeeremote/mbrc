package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.state.PlayerStatusModel
import com.kelsos.mbrc.core.common.state.TrackRating
import com.kelsos.mbrc.core.common.test.testDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

abstract class PlaybackContract {
  sealed interface QueueCommand {
    data class Move(val from: Int, val to: Int) : QueueCommand
    data class Remove(val position: Int) : QueueCommand
  }

  interface Session {
    suspend fun observedQueueCommands(): List<QueueCommand>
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
    suspend fun publishFeedback(value: LfmRating)
    suspend fun changeVolume(increase: Boolean)
    suspend fun confirmVolume(vararg values: Int)
    suspend fun publishMute()
    suspend fun move(from: Int, to: Int)
    suspend fun remove(position: Int)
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
      runCurrent()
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
    session.refuse()
    assertThat(session.connection.value).isEqualTo(ConnectionStatus.Offline)
    session.startPlaying()
    assertThat(session.player.value.state).isNotEqualTo(PlayerState.Playing)
    session.connect()
    session.startPlaying()
    assertThat(session.player.value.state).isEqualTo(PlayerState.Playing)
    session.verifyComplete()
  }

  @Test
  fun `love ban and undo preserve a bomb`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    session.publishBomb()
    session.feedback.test {
      awaitItem()
      for (value in listOf(LfmRating.Loved, LfmRating.Banned, LfmRating.Normal)) {
        session.publishFeedback(value)
        val feedback = awaitItem()
        assertThat(feedback.lfmRating).isEqualTo(value)
        assertThat(feedback.isBomb()).isTrue()
      }
      session.verifyComplete()
      expectNoEvents()
    }
  }

  @Test
  fun `volume steps accumulate before confirmation and respect mute`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    session.startPlaying()
    session.changeVolume(increase = true)
    session.changeVolume(increase = true)
    session.changeVolume(increase = false)
    session.confirmVolume(45, 50, 45)
    assertThat(session.player.value.volume).isEqualTo(45)
    session.publishMute()
    assertThat(session.player.value.mute).isTrue()
    session.changeVolume(increase = false)
    session.changeVolume(increase = true)
    session.confirmVolume(5)
    session.verifyComplete()
  }

  @Test
  fun `queue move and removal preserve positions and order`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    session.move(0, 3)
    session.remove(0)
    assertThat(session.observedQueueCommands()).containsExactly(
      QueueCommand.Move(0, 3),
      QueueCommand.Remove(0)
    ).inOrder()
    session.verifyComplete()
  }
}
