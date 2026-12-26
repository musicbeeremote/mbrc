package com.kelsos.mbrc.feature.misc.output

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kelsos.mbrc.core.common.catalog.OutputDevices
import com.kelsos.mbrc.core.common.catalog.Outputs
import com.kelsos.mbrc.core.common.utilities.Outcome
import com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class OutputSelectionViewModel(
  private val outputs: Outputs,
  private val dispatchers: AppCoroutineDispatchers
) : ViewModel() {
  private val result = MutableStateFlow<Outcome<OutputDevices>?>(null)
  val state = result.asStateFlow()

  fun reload() {
    result.value = null
    request { outputs.getOutputs() }
  }

  fun setOutput(output: String) {
    request { outputs.setOutput(output) }
  }

  private fun request(load: suspend () -> Outcome<OutputDevices>) {
    viewModelScope.launch(dispatchers.network) {
      result.value = load()
    }
  }
}
