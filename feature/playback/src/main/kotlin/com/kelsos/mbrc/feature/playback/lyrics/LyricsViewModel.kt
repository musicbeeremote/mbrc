package com.kelsos.mbrc.feature.playback.lyrics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kelsos.mbrc.core.common.playback.PlaybackCommand
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.settings.ArtistDisplaySettings
import com.kelsos.mbrc.core.common.state.LyricsObservation
import com.kelsos.mbrc.core.common.state.PlayerState
import com.kelsos.mbrc.core.common.state.PlayingPosition
import com.kelsos.mbrc.core.common.state.TrackDetails
import com.kelsos.mbrc.core.common.state.TrackInfo
import com.kelsos.mbrc.core.common.state.displayArtistFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LyricsViewModel(
  appState: LyricsObservation,
  private val controls: PlaybackControls,
  artistDisplaySettings: ArtistDisplaySettings
) : ViewModel() {
  val lyrics: Flow<List<String>> = appState.lyrics
  val playingTrack: StateFlow<TrackInfo> = appState.playingTrack
  val playingPosition: StateFlow<PlayingPosition> = appState.playingPosition
  val trackDetails: StateFlow<TrackDetails> = appState.playingTrackDetails
  val displayArtist: StateFlow<String> =
    appState.displayArtistFlow(artistDisplaySettings.showAlbumArtistFlow)
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        appState.playingTrack.value.artist
      )
  val isPlaying: StateFlow<Boolean> = appState.playerStatus
    .map { it.state == PlayerState.Playing }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

  fun playPause() {
    viewModelScope.launch {
      controls.send(PlaybackCommand.PlayPause)
    }
  }

  fun seek(position: Int) {
    viewModelScope.launch {
      controls.seek(position.toLong())
    }
  }
}
