package com.kelsos.mbrc.core.networking

import java.io.IOException
import java.net.Socket
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber

internal inline fun <T> Socket.closeOnSetupFailure(setup: () -> T): T {
  var completed = false
  try {
    val result = setup()
    completed = true
    return result
  } finally {
    if (!completed) closeSafely()
  }
}

internal fun Socket.closeSafely() {
  try {
    close()
  } catch (e: IOException) {
    Timber.w(e, "Failed to close socket")
  }
}

// Socket reads and connects do not observe coroutine cancellation until the socket closes.
internal suspend fun <T> Socket.setupIo(operation: () -> T): T =
  suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { closeSafely() }
    continuation.resumeWith(runCatching(operation))
  }
