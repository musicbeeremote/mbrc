package com.kelsos.mbrc.feature.playback.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.state.AppStateFlow
import com.kelsos.mbrc.core.common.state.StarRating
import com.kelsos.mbrc.feature.settings.domain.SettingsManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RatingDialogViewModel(
  private val controls: PlaybackControls,
  appState: AppStateFlow,
  settingsManager: SettingsManager
) : ViewModel() {
  private val _rating: MutableStateFlow<Float?> = MutableStateFlow(null)
  val rating: Flow<Float?> get() = _rating

  val halfStarEnabled: StateFlow<Boolean> = settingsManager.halfStarRatingFlow
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

  init {
    viewModelScope.launch {
      appState.playingTrackRating.map { it.rating }.distinctUntilChanged().collect {
        _rating.emit(it)
      }
    }
    viewModelScope.launch {
      controls.requestRating()
    }
  }

  fun changeRating(rating: Float?) {
    val selection = if (rating == null) {
      StarRating.Unrated
    } else {
      StarRating.fromNumber(rating) ?: return
    }
    viewModelScope.launch {
      _rating.emit(rating)
      controls.rate(selection)
    }
  }
}
