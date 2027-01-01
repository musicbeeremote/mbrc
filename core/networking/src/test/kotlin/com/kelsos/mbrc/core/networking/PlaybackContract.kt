package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.ClientObservation
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.test.testDispatcher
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
    val client: ClientObservation

    suspend fun connect()
    suspend fun refuse()
    suspend fun disconnect()
    suspend fun publishTrack(title: String, hasCover: Boolean)
    suspend fun publishPosition(currentMs: Long, totalMs: Long)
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
  fun `existing collectors receive replacement track and position after reconnect`() =
    runTest(testDispatcher) {
      val session = openSession()
      val client = session.client
      session.connect()
      client.playingTrack.test tracks@{
        assertThat(awaitItem().title).isEmpty()
        client.playingPosition.test {
          awaitItem()
          session.publishTrack("First", hasCover = true)
          session.publishPosition(1_000, 30_000)
          runCurrent()
          assertThat(this@tracks.expectMostRecentItem().coverUrl).isNotEmpty()
          assertThat(expectMostRecentItem().current).isEqualTo(1_000L)

          session.disconnect()
          assertThat(client.isConnected).isFalse()
          session.connect()
          assertThat(client.isConnected).isTrue()
          session.publishTrack("Second", hasCover = false)
          session.publishPosition(2_000, 60_000)
          runCurrent()
          val replacement = this@tracks.expectMostRecentItem()
          assertThat(replacement.title).isEqualTo("Second")
          assertThat(replacement.coverUrl).isEmpty()
          assertThat(expectMostRecentItem().current).isEqualTo(2_000L)
          session.verifyComplete()
        }
      }
    }

  @Test
  fun `paused items remain visible and a missing cover clears across reconnect`() =
    runTest(testDispatcher) {
      val session = openSession()
      val client = session.client
      assertThat(client.playingTrack.value.title).isEmpty()
      client.connection.test {
        assertThat(awaitItem()).isEqualTo(ConnectionStatus.Offline)
        session.connect()
        assertThat(awaitItem()).isEqualTo(ConnectionStatus.Connected)
        session.publishTrack("First", hasCover = true)
        session.startPlaying()
        session.publishPosition(1_000, 30_000)
        assertThat(client.playingPosition.value.current).isEqualTo(1_000L)
        assertThat(client.playerStatus.value.state).isEqualTo(PlayerState.Playing)
        session.pause()
        session.acknowledgePause()
        assertThat(client.playerStatus.value.state).isEqualTo(PlayerState.Paused)
        assertThat(client.playingTrack.value.title).isEqualTo("First")
        assertThat(client.playingTrack.value.coverUrl).isNotEmpty()
        session.publishTrack("Second", hasCover = false)
        assertThat(client.playingTrack.value.title).isEqualTo("Second")
        assertThat(client.playingTrack.value.coverUrl).isEmpty()
        session.disconnect()
        assertThat(awaitItem()).isEqualTo(ConnectionStatus.Offline)
        session.connect()
        assertThat(awaitItem()).isEqualTo(ConnectionStatus.Connected)
        session.startPlaying()
        assertThat(client.playerStatus.value.state).isEqualTo(PlayerState.Playing)
        session.verifyComplete()
        expectNoEvents()
      }
    }

  @Test
  fun `one pause intent waits for the server and pauses once`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    assertThat(session.client.connection.value).isEqualTo(ConnectionStatus.Connected)
    session.client.playerStatus.test {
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
    session.client.playingTrackRating.test {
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
    assertThat(session.client.connection.value).isEqualTo(ConnectionStatus.Offline)
    session.startPlaying()
    assertThat(session.client.playerStatus.value.state).isNotEqualTo(PlayerState.Playing)
    session.connect()
    session.startPlaying()
    assertThat(session.client.playerStatus.value.state).isEqualTo(PlayerState.Playing)
    session.verifyComplete()
  }

  @Test
  fun `love ban and undo preserve a bomb`() = runTest(testDispatcher) {
    val session = openSession()
    session.connect()
    session.publishBomb()
    session.client.playingTrackRating.test {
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
    assertThat(session.client.playerStatus.value.volume).isEqualTo(45)
    session.publishMute()
    assertThat(session.client.playerStatus.value.mute).isTrue()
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
