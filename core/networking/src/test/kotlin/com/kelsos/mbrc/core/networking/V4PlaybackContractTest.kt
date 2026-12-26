package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.settings.VolumeStep
import com.kelsos.mbrc.core.common.state.AppState
import com.kelsos.mbrc.core.common.state.ConnectionState
import com.kelsos.mbrc.core.common.state.ConnectionStatus
import com.kelsos.mbrc.core.common.state.LfmRating
import com.kelsos.mbrc.core.common.test.testDispatchers
import com.kelsos.mbrc.core.networking.client.MessageQueueImpl
import com.kelsos.mbrc.core.networking.client.PendingCommandBuffer
import com.kelsos.mbrc.core.networking.client.SocketMessage
import com.kelsos.mbrc.core.networking.client.UiMessage
import com.kelsos.mbrc.core.networking.client.UiMessageQueueImpl
import com.kelsos.mbrc.core.networking.protocol.Clock
import com.kelsos.mbrc.core.networking.protocol.actions.CoverHandler
import com.kelsos.mbrc.core.networking.protocol.actions.PlayerStateHandler
import com.kelsos.mbrc.core.networking.protocol.actions.ProtocolVersionUpdate
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateCover
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateLfmRating
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateLyrics
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateMute
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingTrack
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayState
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlaybackPositionCommand
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayerStatus
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateRating
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateVolume
import com.kelsos.mbrc.core.networking.protocol.base.ProtocolPayload
import com.kelsos.mbrc.core.networking.protocol.payloads.NowPlayingMoveRequest
import com.kelsos.mbrc.core.networking.protocol.usecases.CommandFactoryImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCaseImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.VolumeModifyUseCaseImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.moveTrack
import com.kelsos.mbrc.core.networking.protocol.usecases.removeTrack
import com.squareup.moshi.Moshi
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

class V4PlaybackContractTest : PlaybackContract() {
  override fun TestScope.openSession(): Session = V4Session(this)

  private class V4Session(private val scope: TestScope) : Session {
    private val state = AppState()
    private val status = ConnectionState()
    private val moshi = Moshi.Builder().build()

    private val queue = MessageQueueImpl()
    private val controls = UserActionUseCaseImpl(queue, testDispatchers)
    override val client = LegacyClient(state, status, LegacyPlaybackControls { controls })
    private val sent = mutableListOf<SocketMessage>()
    private val messages = UiMessageQueueImpl()
    private val volume = VolumeModifyUseCaseImpl(
      state,
      queue,
      mockk { every { volumeStepFlow } returns flowOf(VolumeStep.Default) },
      testDispatchers
    )
    private val commands = playbackCommands(state, moshi)
    private val handler = MessageHandlerImpl(
      actionFactory = mockk { every { create(any()) } answers { commands.create(firstArg()) } },
      messageQueue = queue,
      pendingCommands = PendingCommandBuffer(Clock { scope.testScheduler.currentTime }),
      uiMessageQueue = messages,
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
      status.updateConnection(ConnectionStatus.Authenticating)
      messages.messages.test {
        handler.processIncoming(SocketMessage("notallowed"))
        assertThat(awaitItem()).isEqualTo(UiMessage.NotAllowed)
        expectNoEvents()
      }
    }

    override suspend fun disconnect() {
      status.updateConnection(ConnectionStatus.Offline)
    }

    override suspend fun publishTrack(title: String, hasCover: Boolean) {
      val track = mapOf("title" to title, "path" to "library/$title.flac")
      handler.processIncoming(SocketMessage("nowplayingtrack", track))
      val cover = mapOf("status" to if (hasCover) 1 else 404)
      handler.processIncoming(SocketMessage("nowplayingcover", cover))
    }

    override suspend fun publishPosition(currentMs: Long, totalMs: Long) {
      val position = mapOf("current" to currentMs, "total" to totalMs)
      handler.processIncoming(SocketMessage("nowplayingposition", position))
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
      client.send(PlaybackCommand.Pause)
    }

    override suspend fun acknowledgePause() {
      expect(SocketMessage("playerpause", true))
      handler.processIncoming(SocketMessage("playerstate", "Paused"))
    }

    override suspend fun publishFeedback(value: LfmRating) {
      handler.processIncoming(SocketMessage("nowplayinglfmrating", value.toActionString()))
    }

    override suspend fun changeVolume(increase: Boolean) {
      if (increase) volume.tryIncrease() else volume.tryDecrease()
    }

    override suspend fun confirmVolume(vararg values: Int) {
      scope.runCurrent()
      assertThat(sent).containsExactlyElementsIn(values.map { SocketMessage("playervolume", it) })
        .inOrder()
      sent.clear()
      handler.processIncoming(SocketMessage("playervolume", values.last()))
    }

    override suspend fun publishMute() {
      handler.processIncoming(SocketMessage("playermute", true))
    }

    override suspend fun move(from: Int, to: Int) {
      controls.moveTrack(NowPlayingMoveRequest(from, to))
    }

    override suspend fun remove(position: Int) {
      controls.removeTrack(position)
    }

    override suspend fun observedQueueCommands(): List<QueueCommand> {
      scope.runCurrent()
      val commands = sent.map { message ->
        when (message.context) {
          "nowplayinglistmove" -> (message.data as NowPlayingMoveRequest).toCommand()
          "nowplayinglistremove" -> QueueCommand.Remove(message.data as Int)
          else -> error("Unexpected command ${message.context}")
        }
      }
      sent.clear()
      return commands
    }

    private fun NowPlayingMoveRequest.toCommand() = QueueCommand.Move(from, to)

    override suspend fun verifyComplete() {
      scope.advanceTimeBy(COMMAND_QUIET_PERIOD_MS)
      scope.runCurrent()
      assertThat(sent).isEmpty()
    }
  }
}

private const val COMMAND_QUIET_PERIOD_MS = 1_500L

internal fun playbackCommands(state: AppState, moshi: Moshi): CommandFactoryImpl {
  val publisher = mockk<PlayerStateHandler> {
    every { updateTrackDetails(any()) } answers { state.updateTrackDetails(firstArg()) }
    every { playingTrack } returns state.playingTrack
    every { updatePlayingTrack(any()) } answers { state.updatePlayingTrack(firstArg()) }
    every { updatePlayingPosition(any()) } answers { state.updatePlayingPosition(firstArg()) }
    every { updateLyrics(any()) } answers { state.updateLyrics(firstArg()) }
    every { playingTrackRating } returns state.playingTrackRating
    every { updateTrackRating(any()) } answers { state.updateTrackRating(firstArg()) }
    every { playerStatus } returns state.playerStatus
    every { updatePlayerStatus(any()) } answers { state.updatePlayerStatus(firstArg()) }
  }
  val covers = mockk<CoverHandler>(relaxed = true) {
    coEvery { fetchAndStoreCover() } returns "fixture://art"
  }
  return CommandFactoryImpl { type ->
    when (type) {
      ProtocolVersionUpdate::class -> ProtocolVersionUpdate()
      UpdatePlaybackPositionCommand::class -> UpdatePlaybackPositionCommand(moshi, publisher)
      UpdatePlayerStatus::class -> UpdatePlayerStatus(publisher, moshi)
      UpdatePlayState::class -> UpdatePlayState(publisher)
      UpdateRating::class -> UpdateRating(publisher)
      UpdateLfmRating::class -> UpdateLfmRating(publisher)
      UpdateMute::class -> UpdateMute(publisher)
      UpdateVolume::class -> UpdateVolume(publisher)
      UpdateLyrics::class -> UpdateLyrics(moshi, publisher)
      UpdateNowPlayingTrack::class -> UpdateNowPlayingTrack(publisher, mockk(relaxed = true), moshi)
      UpdateCover::class -> UpdateCover(moshi, covers, publisher)
      else -> error("Unexpected action $type")
    }
  }
}
