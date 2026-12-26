package com.kelsos.mbrc.core.common.catalog

import com.kelsos.mbrc.core.common.utilities.Outcome

data class OutputDevices(val devices: List<String> = emptyList(), val active: String = "")

interface Outputs {
  suspend fun getOutputs(): Outcome<OutputDevices>

  suspend fun setOutput(active: String): Outcome<OutputDevices>
}
