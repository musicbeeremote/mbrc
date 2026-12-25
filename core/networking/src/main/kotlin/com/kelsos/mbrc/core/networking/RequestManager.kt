package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers
import com.kelsos.mbrc.core.networking.client.SocketMessage
import com.kelsos.mbrc.core.networking.data.DeserializationAdapter
import com.kelsos.mbrc.core.networking.data.SerializationAdapter
import com.kelsos.mbrc.core.networking.protocol.base.Protocol
import com.kelsos.mbrc.core.networking.protocol.base.ProtocolPayload
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import java.io.IOException
import java.net.Socket
import kotlinx.coroutines.withContext

interface RequestManager {
  suspend fun openConnection(handshake: Boolean = true): ActiveConnection

  suspend fun request(connection: ActiveConnection, message: SocketMessage): String
}

class RequestManagerImpl(
  private val serializationAdapter: SerializationAdapter,
  private val deserializationAdapter: DeserializationAdapter,
  private val clientIdProvider: ClientIdProvider,
  private val connectionProvider: DefaultConnectionProvider,
  private val dispatchers: AppCoroutineDispatchers
) : RequestManager {
  override suspend fun openConnection(handshake: Boolean): ActiveConnection =
    openConnection(handshake, Socket())

  internal suspend fun openConnection(handshake: Boolean, socket: Socket): ActiveConnection =
    socket.closeOnSetupFailure {
      withContext(dispatchers.network) {
        val settings = connectionProvider.getDefault() ?: throw NoDefaultConnectionException()
        val connection = socket.setupIo {
          socket.soTimeout = SO_TIMEOUT_MS
          socket.connect(settings.toSocketAddress(), Connection.CONNECT_TIMEOUT)
          ActiveConnection(socket, socket.getInputStream().bufferedReader())
        }
        if (handshake) socket.completeHandshake(connection)
        connection
      }
    }

  private suspend fun Socket.completeHandshake(connection: ActiveConnection) {
    setupIo {
      connection.send(SocketMessage.create(Protocol.Player, "Android").getBytes())
      if (connection.expectReply(Protocol.Player).data != "MusicBee") {
        throw IOException("Unexpected auxiliary player greeting")
      }
    }
    val request = protocolRequest()
    val version = setupIo {
      connection.send(request)
      connection.expectReply(Protocol.ProtocolTag).data
    }
    if (!isSupportedVersion(version)) {
      throw IOException("Unsupported auxiliary protocol version")
    }
  }

  private fun isSupportedVersion(value: Any): Boolean {
    val version = value.toString()
    return VERSION_FORMAT.matches(version) &&
      version.substringBefore('.').toIntOrNull() in Protocol.supportedVersions
  }

  private fun ActiveConnection.expectReply(expected: Protocol): SocketMessage {
    val line = readLine()
    if (line.isBlank()) throw IOException("Missing auxiliary handshake reply")

    val message = decodeHandshakeReply(line)
    val context = Protocol.fromString(message.context)
    if (context == Protocol.ClientNotAllowed) throw IOException("Auxiliary connection refused")
    if (context != expected) throw IOException("Expected auxiliary reply ${expected.context}")
    return message
  }

  private fun decodeHandshakeReply(line: String): SocketMessage = try {
    deserializationAdapter.objectify(line, SocketMessage::class)
  } catch (e: JsonDataException) {
    throw UnexpectedHandshakeReplyException(e)
  } catch (e: JsonEncodingException) {
    throw UnexpectedHandshakeReplyException(e)
  } catch (e: IllegalStateException) {
    throw UnexpectedHandshakeReplyException(e)
  }

  private suspend fun protocolRequest(): ByteArray =
    SocketMessage.create(Protocol.ProtocolTag, getProtocolPayload()).getBytes()

  private suspend fun getProtocolPayload(): ProtocolPayload = ProtocolPayload(
    noBroadcast = true,
    protocolVersion = Protocol.Companion.PROTOCOL_VERSION,
    clientId = clientIdProvider.getClientId()
  )

  override suspend fun request(connection: ActiveConnection, message: SocketMessage): String =
    withContext(dispatchers.network) {
      connection.send(message.getBytes())
      val readLine = connection.readLine()
      return@withContext readLine.ifEmpty {
        connection.readLine()
      }
    }

  private fun SocketMessage.getBytes(): ByteArray =
    (serializationAdapter.stringify(this) + "\r\n").toByteArray()

  companion object {
    private val VERSION_FORMAT = Regex("""[0-9]+(?:[.]0+)?""")
    private const val SO_TIMEOUT_MS = 20_000
  }
}
