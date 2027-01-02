package com.kelsos.mbrc.core.common.state

import kotlinx.coroutines.flow.StateFlow

interface PlayerObservation {
  val playerStatus: StateFlow<PlayerStatusModel>
  val playingTrack: StateFlow<TrackInfo>
  val playingTrackRating: StateFlow<TrackRating>
  val playingTrackDetails: StateFlow<TrackDetails>
  val playingPosition: StateFlow<PlayingPosition>
}

interface LyricsObservation : PlayerObservation {
  val lyrics: StateFlow<List<String>>
}

interface ClientObservation :
  PlayerObservation,
  ConnectionStateFlow
