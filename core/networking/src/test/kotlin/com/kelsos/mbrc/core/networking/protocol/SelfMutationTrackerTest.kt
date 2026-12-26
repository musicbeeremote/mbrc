package com.kelsos.mbrc.core.networking.protocol

import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.ConnectionState
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SelfMutationTrackerTest {

  private val connection = ConnectionState()

  private fun tracker(clock: Clock, windowMs: Long = 100L) =
    SelfMutationTracker(clock, SelfMutationConfig(windowMs = windowMs), connection)

  @Test
  fun `wasRecentlyMarked returns false before any mark`() = runTest {
    val tracker = tracker(clock = { 1_000L })

    assertThat(tracker.wasRecentlyMarked()).isFalse()
  }

  @Test
  fun `wasRecentlyMarked returns true within the window after mark`() = runTest {
    var now = 1_000L
    val tracker = tracker(clock = { now })

    tracker.submit {}
    now = 1_050L

    assertThat(tracker.wasRecentlyMarked()).isTrue()
  }

  @Test
  fun `wasRecentlyMarked returns false once the window elapses`() = runTest {
    var now = 1_000L
    val tracker = tracker(clock = { now })

    tracker.submit {}
    now = 1_101L

    assertThat(tracker.wasRecentlyMarked()).isFalse()
  }

  @Test
  fun `mark resets the window so a later broadcast is still skipped`() = runTest {
    var now = 1_000L
    val tracker = tracker(clock = { now })

    tracker.submit {}
    now = 1_080L
    tracker.submit {}
    now = 1_170L

    assertThat(tracker.wasRecentlyMarked()).isTrue()
  }

  @Test
  fun reconnectAllowsRefreshWithinSuppressionWindow() = runTest {
    val tracker = tracker(clock = { 1_000L })
    connection.updateConnection(ConnectionStatus.Connected)
    tracker.submit {}
    connection.updateConnection(ConnectionStatus.Offline)
    connection.updateConnection(ConnectionStatus.Connected)

    assertThat(tracker.wasRecentlyMarked()).isFalse()
  }

  @Test
  fun failedSubmissionDoesNotHideTheNextRefresh() = runTest {
    val tracker = tracker(clock = { 1_000L })
    val failure = IOException("offline")

    val result = runCatching { tracker.submit { throw failure } }

    assertThat(result.exceptionOrNull()).isSameInstanceAs(failure)
    assertThat(tracker.wasRecentlyMarked()).isFalse()
  }

  @Test
  fun suppressionEndsExactlyAtTheWindowBoundary() = runTest {
    var now = 1_000L
    val tracker = tracker(clock = { now })
    tracker.submit {}
    now += 100
    assertThat(tracker.wasRecentlyMarked()).isFalse()
  }
}
