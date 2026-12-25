package com.kelsos.mbrc.core.networking

import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.state.AppState
import com.kelsos.mbrc.core.common.state.ConnectionState
import com.kelsos.mbrc.core.common.test.testDispatchers
import com.kelsos.mbrc.core.networking.client.MessageQueueImpl
import com.kelsos.mbrc.core.networking.client.PendingCommandBuffer
import com.kelsos.mbrc.core.networking.client.SocketMessage
import com.kelsos.mbrc.core.networking.client.UiMessageQueueImpl
import com.kelsos.mbrc.core.networking.protocol.Clock
import com.kelsos.mbrc.core.networking.protocol.actions.PlayerStateHandler
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayState
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayerStatus
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateRating
import com.kelsos.mbrc.core.networking.protocol.base.Protocol
import com.kelsos.mbrc.core.networking.protocol.base.ProtocolAction
import com.kelsos.mbrc.core.networking.protocol.base.ProtocolPayload
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCaseImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.pause
import com.squareup.moshi.Moshi
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

class V4PlaybackContractTest : PlaybackContract() {
  override fun TestScope.openSession(): Session = V4Session(this)

  private class V4Session(private val scope: TestScope) : Session {
    private val state = AppState()
    private val status = ConnectionState()
    override val connection = status.connection
    override val player = state.playerStatus
    override val feedback = state.playingTrackRating
    private val moshi = Moshi.Builder().build()

    private val queue = MessageQueueImpl()
    private val controls = UserActionUseCaseImpl(queue, testDispatchers)
    private val sent = mutableListOf<SocketMessage>()
    private val publisher = mockk<PlayerStateHandler> {
      every { playingTrackRating } returns state.playingTrackRating
      every { updateTrackRating(any()) } answers { state.updateTrackRating(firstArg()) }
      every { playerStatus } returns state.playerStatus
      every { updatePlayerStatus(any()) } answers { state.updatePlayerStatus(firstArg()) }
    }
    private val handler = MessageHandlerImpl(
      actionFactory = mockk {
        every { create(Protocol.ProtocolTag) } returns ProtocolAction {}
        every { create(Protocol.PlayerStatus) } returns UpdatePlayerStatus(publisher, moshi)
        every { create(Protocol.NowPlayingRating) } returns UpdateRating(publisher)
        every { create(Protocol.PlayerState) } returns UpdatePlayState(publisher)
      },
      messageQueue = queue,
      pendingCommands = PendingCommandBuffer(Clock { scope.testScheduler.currentTime }),
      uiMessageQueue = UiMessageQueueImpl(),
      connectionState = status,
      clientIdProvider = { "client" },
      librarySyncTrigger = mockk(relaxed = true),
      dispatchers = testDispatchers
    )

    init {
      scope.backgroundScope.launch {
        handler.processOutgoing { sent.add(it) }
      }
      scope.runCurrent()
    }

    private fun expect(message: SocketMessage) {
      scope.runCurrent()
      assertThat(sent).containsExactly(message)
      sent.clear()
    }

    private suspend fun begin() {
      handler.startHandshake()
      expect(SocketMessage("player", "Android"))
    }

    override suspend fun connect() {
      begin()
      handler.processIncoming(SocketMessage("player", "MusicBee"))
      expect(SocketMessage("protocol", ProtocolPayload("client", false, 4)))
      handler.processIncoming(SocketMessage("protocol", 4))
      expect(SocketMessage("init"))
    }

    override suspend fun refuse() {
      begin()
      handler.processIncoming(SocketMessage("notallowed"))
    }

    override suspend fun startPlaying() {
      val adapter = moshi.adapter(SocketMessage::class.java)
      handler.processIncoming(requireNotNull(adapter.fromJson(ScriptedV4Peer.PLAYER_STATUS)))
    }

    override suspend fun publishBomb() {
      handler.processIncoming(SocketMessage("nowplayingrating", "0"))
    }

    override suspend fun clearRating() {
      handler.processIncoming(SocketMessage("nowplayingrating", ""))
    }

    override suspend fun pause() {
      controls.pause()
    }

    override suspend fun acknowledgePause() {
      expect(SocketMessage("playerpause", true))
      handler.processIncoming(SocketMessage("playerstate", "Paused"))
    }

    override suspend fun verifyComplete() {
      scope.runCurrent()
      assertThat(sent).isEmpty()
    }
  }
}
