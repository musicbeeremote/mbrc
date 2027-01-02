package com.kelsos.mbrc.core.common.client

import kotlinx.coroutines.flow.StateFlow

/**
 * Carries the number of commands that were given up on and never reached the player, so the user
 * can be told the tap was lost.
 *
 * Deliberately not part of [UiMessageQueue]: that is a replay-less shared flow, so a message emitted
 * while no screen is composed is discarded. Commands age out precisely when nothing is on screen,
 * the app sitting in the background with no connection, so the notice has to wait for someone to
 * show it to. Losses accumulate until [acknowledge], which also collapses a burst into one message.
 */
interface DroppedCommandNotice {
  val pending: StateFlow<Int>

  fun record(count: Int)

  fun acknowledge()
}
