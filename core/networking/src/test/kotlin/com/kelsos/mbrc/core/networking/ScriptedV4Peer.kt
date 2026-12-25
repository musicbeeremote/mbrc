package com.kelsos.mbrc.core.networking

import com.google.common.truth.Truth.assertThat
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal class ScriptedV4Peer(private val server: ServerSocket) {
  data class Exchange(val request: String, val reply: String?)

  suspend fun <T> serve(vararg script: Exchange, client: suspend () -> T): T = coroutineScope {
    val peer = async(Dispatchers.IO) {
      server.soTimeout = TIMEOUT_MS
      server.accept().use { socket ->
        socket.soTimeout = TIMEOUT_MS
        val input = socket.getInputStream().buffered()
        val output = socket.getOutputStream()
        for ((request, reply) in script) {
          val expected = "$request\r\n".encodeToByteArray()
          val actual = input.readNBytes(expected.size)
          assertThat(actual.decodeToString()).isEqualTo(expected.decodeToString())
          if (reply == null) {
            socket.shutdownOutput()
            break
          }
          output.write("$reply\r\n".encodeToByteArray())
        }
        assertThat(input.read()).isEqualTo(-1)
      }
    }
    val result = client()
    peer.await()
    result
  }

  companion object {
    private val TIMEOUT_MS = TimeUnit.SECONDS.toMillis(5).toInt()

    val greeting = Exchange(
      """{"context":"player","data":"Android"}""",
      """{"context":"player","data":"MusicBee"}"""
    )

    const val PLAYER_STATUS =
      """{"context":"playerstatus","data":{"playermute":false,"playerstate":"Playing",""" +
        """"playerrepeat":"None","playershuffle":"off","scrobbler":false,"playervolume":"40"}}"""

    val initialState = listOf(
      """{"context":"nowplayingtrack","data":{"title":"Été","path":"library/one.flac"}}""",
      """{"context":"nowplayingrating","data":"0"}""",
      """{"context":"nowplayinglfmrating","data":"Normal"}""",
      PLAYER_STATUS,
      """{"context":"nowplayingcover","data":{"status":1}}""",
      """{"context":"nowplayinglyrics","data":{"status":200,"lyrics":"Synthetic line"}}"""
    )

    val auxiliaryHandshake = arrayOf(
      greeting,
      Exchange(
        """{"context":"protocol","data":{"client_id":"client","no_broadcast":true,""" +
          """"protocol_version":4}}""",
        """{"context":"protocol","data":4}"""
      )
    )
  }
}
