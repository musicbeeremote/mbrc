package com.kelsos.mbrc.core.common.catalog

enum class QueuePlacement { Next, Last, Now, AddAll }

data class QueueSelection(val paths: List<String>, val startPath: String? = null)

enum class QueueResult { Confirmed, Rejected }

interface QueueWriter {
  suspend fun queue(placement: QueuePlacement, selection: QueueSelection): QueueResult
}

data class QueueEntry(val index: Int) {
  init {
    require(index in 0 until Int.MAX_VALUE)
  }

  val position: Int get() = index + 1
}

data class FinalIndex(val index: Int) {
  init {
    require(index in 0 until Int.MAX_VALUE)
  }

  val position: Int get() = index + 1
}

/** Completion indicates submission. The V4 reply is handled separately. */
interface QueueControls {
  suspend fun play(entry: QueueEntry)

  suspend fun remove(entry: QueueEntry)

  suspend fun move(entry: QueueEntry, destination: FinalIndex)
}

interface CatalogControls {
  suspend fun playAll(shuffle: Boolean)

  suspend fun playPlaylist(id: PlaylistId)
}
