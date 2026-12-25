package com.kelsos.mbrc.core.networking

import java.io.IOException
import java.net.Socket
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
