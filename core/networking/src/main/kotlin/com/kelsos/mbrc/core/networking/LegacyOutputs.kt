package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.catalog.OutputDevices
import com.kelsos.mbrc.core.common.catalog.Outputs
import com.kelsos.mbrc.core.common.utilities.AppError
import com.kelsos.mbrc.core.common.utilities.Outcome
import com.kelsos.mbrc.core.networking.api.OutputApi
import com.kelsos.mbrc.core.networking.dto.OutputResponse
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException

class LegacyOutputs(private val api: OutputApi) : Outputs {
  override suspend fun getOutputs() = request { api.getOutputs() }

  override suspend fun setOutput(active: String) = request { api.setOutput(active) }

  private suspend fun request(load: suspend () -> OutputResponse): Outcome<OutputDevices> = try {
    val response = load()
    Outcome.Success(OutputDevices(response.devices, response.active))
  } catch (e: IOException) {
    val error = when (e.cause ?: e) {
      is NoDefaultConnectionException -> AppError.NotConnected
      is SocketException -> AppError.ConnectionRefused
      is SocketTimeoutException -> AppError.NetworkTimeout
      else -> AppError.Unknown(e)
    }
    Outcome.Failure(error)
  }
}
