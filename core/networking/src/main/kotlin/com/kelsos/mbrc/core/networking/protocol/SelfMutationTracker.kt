package com.kelsos.mbrc.core.networking.protocol

import com.kelsos.mbrc.core.common.state.ConnectionStateFlow
import java.util.concurrent.atomic.AtomicReference

fun interface Clock {
  fun now(): Long
}

data class SelfMutationConfig(val windowMs: Long = DEFAULT_WINDOW_MS) {
  companion object {
    const val DEFAULT_WINDOW_MS: Long = 3_000L
  }
}

/** Avoids a second paging invalidation when V4 broadcasts our own move or removal. */
class SelfMutationTracker(
  private val clock: Clock,
  config: SelfMutationConfig,
  private val connection: ConnectionStateFlow
) {
  private data class Mark(val timeMs: Long, val generation: Long)

  private val windowMs = config.windowMs
  private val lastMark = AtomicReference<Mark?>()

  suspend fun submit(action: suspend () -> Unit) {
    val mark = Mark(clock.now(), connection.connectionGeneration)
    lastMark.set(mark)
    var submitted = false
    try {
      action()
      submitted = true
    } finally {
      if (!submitted) lastMark.compareAndSet(mark, null)
    }
  }

  fun wasRecentlyMarked(): Boolean {
    val mark = lastMark.get() ?: return false
    return mark.generation == connection.connectionGeneration &&
      clock.now() - mark.timeMs in 0 until windowMs
  }
}
