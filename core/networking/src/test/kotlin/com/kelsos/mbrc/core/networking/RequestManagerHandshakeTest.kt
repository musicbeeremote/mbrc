package com.kelsos.mbrc.core.networking

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.kelsos.mbrc.core.common.data.ConnectionSettings
import com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers
import com.kelsos.mbrc.core.networking.ScriptedV4Peer.Exchange
import com.kelsos.mbrc.core.networking.api.LibraryApiImpl
import com.kelsos.mbrc.core.networking.api.PlaybackApiImpl
import com.kelsos.mbrc.core.networking.client.ConnectivityVerifierImpl
import com.kelsos.mbrc.core.networking.data.DeserializationAdapterImpl
import com.kelsos.mbrc.core.networking.data.SerializationAdapterImpl
import com.kelsos.mbrc.core.networking.protocol.models.PageAdapterFactory
import com.squareup.moshi.Moshi
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Test

/** Loopback sockets require real I/O dispatchers. */
class RequestManagerHandshakeTest {

  private val ioDispatchers = object : AppCoroutineDispatchers {
    override val main: CoroutineDispatcher = Dispatchers.IO
    override val default: CoroutineDispatcher get() = io
    override val io: CoroutineDispatcher = Dispatchers.IO
    override val database: CoroutineDispatcher = Dispatchers.IO
    override val network: CoroutineDispatcher = Dispatchers.IO
  }

  private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
  private val moshi = Moshi.Builder().add(PageAdapterFactory).build()
  private val clientIdProvider = mockk<ClientIdProvider>().also {
    coEvery { it.getClientId() } returns "client"
  }
  private val manager = RequestManagerImpl(
    serializationAdapter = SerializationAdapterImpl(moshi),
    deserializationAdapter = DeserializationAdapterImpl(moshi),
    clientIdProvider = clientIdProvider,
    connectionProvider = {
      ConnectionSettings(
        address = InetAddress.getLoopbackAddress().hostAddress!!,
        port = server.localPort,
        name = "test",
        isDefault = true,
        id = 1
      )
    },
    dispatchers = ioDispatchers
  )

  private val peer = ScriptedV4Peer(server)
  private val api = ApiBase(DeserializationAdapterImpl(moshi), manager)

  @Test
  fun `main and auxiliary sockets time out and close on failed connect`() = runTest {
    val attempts = listOf<suspend (Socket) -> Unit>(
      { Connection.connect(server.localSocketAddress, it) },
      { manager.openConnection(handshake = true, socket = it) },
      { manager.openConnection(handshake = false, socket = it) }
    )
    for (attempt in attempts) {
      val socket = object : Socket() {
        override fun connect(endpoint: SocketAddress, timeout: Int) {
          assertThat(timeout).isEqualTo(8_000)
          throw SocketTimeoutException()
        }
      }
      val failure = runCatching { attempt(socket) }.exceptionOrNull()
      assertThat(failure).isInstanceOf(SocketTimeoutException::class.java)
      assertThat(socket.isClosed).isTrue()
    }
  }

  @Test
  fun `cancellation before handing off a connected probe closes its socket`() = runTest {
    val owner = Job()
    val socket = object : Socket() {
      override fun getInputStream() = super.getInputStream().also { owner.cancel() }
    }
    val failure = runCatching {
      withContext(owner) { manager.openConnection(handshake = false, socket = socket) }
    }.exceptionOrNull()
    assertThat(failure).isInstanceOf(CancellationException::class.java)
    assertThat(socket.isClosed).isTrue()
  }

  @Test
  fun `cancellation on the network dispatcher cannot hand off a probe`() = runTest {
    val owner = Job()
    val socket = object : Socket() {
      override fun getInputStream() = super.getInputStream().also { owner.cancel() }
    }
    val failure = runCatching {
      withContext(owner + ioDispatchers.network) {
        manager.openConnection(handshake = false, socket = socket)
      }
    }.exceptionOrNull()
    assertThat(failure).isInstanceOf(CancellationException::class.java)
    assertThat(socket.isClosed).isTrue()
  }

  @Test
  fun `cancelling while waiting for the auxiliary greeting interrupts the read`() = runTest {
    assertCancellationClosesSocket(afterGreeting = false)
  }

  @Test
  fun `cancelling while waiting for protocol confirmation interrupts the read`() = runTest {
    assertCancellationClosesSocket(afterGreeting = true)
  }

  private suspend fun assertCancellationClosesSocket(afterGreeting: Boolean) = coroutineScope {
    val attempt = async(ioDispatchers.network) { manager.openConnection().use {} }
    withContext(ioDispatchers.io) {
      server.soTimeout = 5_000
      server.accept().use { peer ->
        peer.soTimeout = 2_000
        val input = peer.getInputStream().bufferedReader()
        assertThat(input.readLine()).isEqualTo(ScriptedV4Peer.greeting.request)
        if (afterGreeting) {
          peer.getOutputStream().write("${ScriptedV4Peer.greeting.reply}\r\n".encodeToByteArray())
          assertThat(input.readLine()).isEqualTo(ScriptedV4Peer.auxiliaryHandshake.last().request)
        }
        attempt.cancel()
        assertThat(input.read()).isEqualTo(-1)
      }
    }
    attempt.join()
    assertThat(attempt.isCancelled).isTrue()
  }

  @Test
  fun `auxiliary socket closes if acquiring the input stream fails`() = runTest {
    val socket = object : Socket() {
      override fun getInputStream() = throw IOException("Input unavailable")
    }
    val failure = runCatching { manager.openConnection(true, socket) }.exceptionOrNull()
    assertThat(failure).hasMessageThat().isEqualTo("Input unavailable")
    assertThat(socket.isClosed).isTrue()
  }

  @Test
  fun `auxiliary socket closes if writing the greeting fails`() = runTest {
    val socket = object : Socket() {
      override fun getOutputStream() = throw IOException("Output unavailable")
    }
    val failure = runCatching { manager.openConnection(true, socket) }.exceptionOrNull()
    assertThat(failure).hasMessageThat().isEqualTo("Output unavailable")
    assertThat(socket.isClosed).isTrue()
  }

  @Test
  fun `reachability probe skips the player handshake`() = runTest {
    val probe = """{"context":"verifyconnection","data":""}"""
    val verifier = ConnectivityVerifierImpl(
      DeserializationAdapterImpl(moshi),
      manager,
      ioDispatchers
    )
    assertThat(peer.serve(Exchange(probe, probe)) { verifier.verify() }).isTrue()
  }

  @Test
  fun `one auxiliary session reads every track once across the page boundary`() = runTest {
    val sources = List(801) { "library/Track-$it.flac" }
    val pages = peer.serve(
      *ScriptedV4Peer.auxiliaryHandshake,
      tracks(0, sources.take(800)),
      tracks(800, sources.drop(800))
    ) {
      LibraryApiImpl(api).getTracks(null).toList()
    }

    assertThat(pages.map { it.size }).containsExactly(800, 1).inOrder()
    assertThat(pages.flatten().map { it.src }).containsExactlyElementsIn(sources).inOrder()
  }

  @Test
  fun `disconnect during pagination preserves the first page and fails the stream`() = runTest {
    val sources = List(800) { "library/Track-$it.flac" }
    peer.serve(
      *ScriptedV4Peer.auxiliaryHandshake,
      tracks(0, sources),
      tracks(800, emptyList()).copy(reply = null)
    ) {
      LibraryApiImpl(api).getTracks(null).test {
        assertThat(awaitItem().map { it.src }).containsExactlyElementsIn(sources).inOrder()
        assertThat(awaitError()).isInstanceOf(IOException::class.java)
      }
    }
  }

  private fun tracks(offset: Int, sources: List<String>): Exchange {
    val rows = sources.joinToString(",") { """{"title":"Été","src":"$it"}""" }
    return Exchange(
      """{"context":"browsetracks","data":{"offset":$offset,"limit":800}}""",
      """{"context":"browsetracks","data":{"offset":$offset,"limit":800,"total":801,""" +
        """"data":[$rows]}}"""
    )
  }

  @Test
  fun `cover request returns synthetic artwork and closes the auxiliary connection`() = runTest {
    val cover = peer.serve(
      *ScriptedV4Peer.auxiliaryHandshake,
      Exchange(
        """{"context":"nowplayingcover","data":""}""",
        """{"context":"nowplayingcover","data":{"status":200,"cover":"AQID"}}"""
      )
    ) {
      PlaybackApiImpl(api).getCover()
    }
    assertThat(cover.cover).isEqualTo("AQID")
    assertThat(cover.status).isEqualTo(200)
  }

  @Test
  fun `disconnect before artwork reply is a failed read`() = runTest {
    peer.serve(
      *ScriptedV4Peer.auxiliaryHandshake,
      Exchange("""{"context":"nowplayingcover","data":""}""", null)
    ) {
      val error = runCatching { PlaybackApiImpl(api).getCover() }.exceptionOrNull()
      assertThat(error).isInstanceOf(IOException::class.java)
    }
  }

  @After
  fun tearDown() {
    server.close()
  }

  @Test
  fun `EOF before greeting fails the auxiliary handshake`() = runTest {
    assertHandshakeFails(ScriptedV4Peer.greeting.copy(reply = null))
  }

  @Test
  fun `EOF before protocol confirmation fails the auxiliary handshake`() = runTest {
    assertHandshakeFails(
      ScriptedV4Peer.greeting,
      ScriptedV4Peer.auxiliaryHandshake.last().copy(reply = null)
    )
  }

  @Test
  fun `blank greeting fails the auxiliary handshake`() = runTest {
    assertHandshakeFails(ScriptedV4Peer.greeting.copy(reply = ""))
  }

  @Test
  fun `refusal closes the auxiliary connection without waiting for server EOF`() = runTest {
    val refusal = """{"context":"notallowed","data":""}"""
    assertHandshakeFails(
      ScriptedV4Peer.greeting,
      ScriptedV4Peer.auxiliaryHandshake.last().copy(reply = refusal)
    )
  }

  @Test
  fun `an echoed Android greeting is rejected before sending the client id`() = runTest {
    assertHandshakeFails(ScriptedV4Peer.greeting.copy(reply = ScriptedV4Peer.greeting.request))
  }

  @Test
  fun `protocol confirmation cannot replace the greeting`() = runTest {
    assertHandshakeFails(ScriptedV4Peer.greeting.copy(reply = protocolReply("4")))
  }

  @Test
  fun `duplicate greeting cannot replace protocol confirmation`() = runTest {
    assertHandshakeFails(*handshakeWith(ScriptedV4Peer.greeting.reply))
  }

  @Test
  fun `auxiliary negotiation accepts legacy versions and current version`() = runTest {
    for (version in listOf("2", "\"3\"", "4.0", "\"4.0\"")) {
      peer.serve(*handshakeWith(protocolReply(version))) {
        manager.openConnection().use {}
      }
    }
  }

  @Test
  fun `auxiliary negotiation rejects invalid and unsupported versions`() = runTest {
    for (version in listOf("1", "5", "6", "4.5", "\"4f\"", "\"4.5\"", "\"invalid\"")) {
      assertHandshakeFails(*handshakeWith(protocolReply(version)))
    }
  }

  private fun protocolReply(version: String) = """{"context":"protocol","data":$version}"""

  private fun handshakeWith(reply: String?) = arrayOf(
    ScriptedV4Peer.greeting,
    ScriptedV4Peer.auxiliaryHandshake.last().copy(reply = reply)
  )

  private suspend fun assertHandshakeFails(vararg exchanges: Exchange) {
    peer.serve(*exchanges) {
      val failure = runCatching { manager.openConnection().use {} }.exceptionOrNull()
      assertThat(failure).isInstanceOf(IOException::class.java)
    }
  }

  private fun assertRejected(reply: String) = runTest {
    peer.serve(Exchange("""{"context":"player","data":"Android"}""", reply)) {
      val thrown = runCatching { manager.openConnection() }.exceptionOrNull()
      assertWithMessage("callers only handle IOException, so the failure must be one")
        .that(thrown)
        .isInstanceOf(IOException::class.java)
      assertThat(thrown).isInstanceOf(UnexpectedHandshakeReplyException::class.java)
    }
  }

  @Test
  fun `a service answering a bare number fails the connection instead of crashing`() {
    assertRejected("42")
  }

  @Test
  fun `a service answering text that is not json fails the connection`() {
    assertRejected("HTTP/1.1 400 Bad Request")
  }

  @Test
  fun `a service answering json null fails the connection instead of crashing`() {
    assertRejected("null")
  }
}
