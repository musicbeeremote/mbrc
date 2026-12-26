package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.catalog.CatalogControls
import com.kelsos.mbrc.core.common.catalog.FinalIndex
import com.kelsos.mbrc.core.common.catalog.PlaylistId
import com.kelsos.mbrc.core.common.catalog.QueueControls
import com.kelsos.mbrc.core.common.catalog.QueueEntry
import com.kelsos.mbrc.core.common.catalog.QueuePlacement
import com.kelsos.mbrc.core.common.catalog.QueueResult
import com.kelsos.mbrc.core.common.catalog.QueueSelection
import com.kelsos.mbrc.core.common.catalog.QueueWriter
import com.kelsos.mbrc.core.networking.api.QueueApi
import com.kelsos.mbrc.core.networking.dto.QueuePayload
import com.kelsos.mbrc.core.networking.protocol.SelfMutationTracker
import com.kelsos.mbrc.core.networking.protocol.base.Protocol
import com.kelsos.mbrc.core.networking.protocol.payloads.NowPlayingMoveRequest
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCase
import com.kelsos.mbrc.core.networking.protocol.usecases.moveTrack
import com.kelsos.mbrc.core.networking.protocol.usecases.performUserAction
import com.kelsos.mbrc.core.networking.protocol.usecases.playAllLibrary
import com.kelsos.mbrc.core.networking.protocol.usecases.playTrack
import com.kelsos.mbrc.core.networking.protocol.usecases.removeTrack

class LegacyQueueWriter(private val api: QueueApi) : QueueWriter {
  override suspend fun queue(placement: QueuePlacement, selection: QueueSelection): QueueResult {
    val type = when (placement) {
      QueuePlacement.Next -> "next"
      QueuePlacement.Last -> "last"
      QueuePlacement.Now -> "now"
      QueuePlacement.AddAll -> "add-all"
    }
    val response = api.queue(QueuePayload(type, selection.paths, selection.startPath))
    return if (response.code == ApiStatus.SUCCESS) QueueResult.Confirmed else QueueResult.Rejected
  }
}

class LegacyQueueControls(
  private val actions: UserActionUseCase,
  private val tracker: SelfMutationTracker
) : QueueControls {
  override suspend fun play(entry: QueueEntry) {
    actions.playTrack(entry.position)
  }

  override suspend fun remove(entry: QueueEntry) {
    tracker.submit { actions.removeTrack(entry.index) }
  }

  override suspend fun move(entry: QueueEntry, destination: FinalIndex) {
    tracker.submit { actions.moveTrack(NowPlayingMoveRequest(entry.index, destination.index)) }
  }
}

class LegacyCatalogControls(private val actions: UserActionUseCase) : CatalogControls {
  override suspend fun playAll(shuffle: Boolean) {
    actions.playAllLibrary(shuffle)
  }

  override suspend fun playPlaylist(id: PlaylistId) {
    actions.performUserAction(Protocol.PlaylistPlay, id.value)
  }
}
