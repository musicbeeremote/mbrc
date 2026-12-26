package com.kelsos.mbrc.core.common.catalog

import com.kelsos.mbrc.core.common.data.Progress
import com.kelsos.mbrc.core.common.state.TrackDetails
import kotlinx.coroutines.flow.Flow

data class CatalogGenre(val genre: String = "", val count: Int = 0)
data class CatalogArtist(val artist: String = "", val count: Int = 0)
data class CatalogAlbum(val artist: String = "", val album: String = "", val count: Int = 0)

data class CatalogTrack(
  val artist: String = "",
  val title: String = "",
  val src: String = "",
  val trackno: Int = 0,
  val disc: Int = 0,
  val albumArtist: String = "",
  val album: String = "",
  val genre: String = "",
  val year: String = ""
)

data class PlaylistId(val value: String)
data class StationSource(val value: String)
data class CatalogPlaylist(val name: String, val id: PlaylistId)
data class CatalogStation(val name: String, val source: StationSource)

data class ArtworkRequest(val artist: String?, val album: String?, val hash: String?)
data class ArtworkResult(val request: ArtworkRequest, val artwork: Artwork)

sealed interface Artwork {
  data object Unchanged : Artwork
  data object Missing : Artwork
  data class Available(val encoded: String, val hash: String) : Artwork
}

interface LibraryCatalog {
  fun getAlbums(progress: Progress?): Flow<List<CatalogAlbum>>

  fun getArtists(progress: Progress?): Flow<List<CatalogArtist>>

  fun getGenres(progress: Progress?): Flow<List<CatalogGenre>>

  fun getTracks(progress: Progress?): Flow<List<CatalogTrack>>

  fun getCovers(covers: List<ArtworkRequest>, progress: Progress?): Flow<ArtworkResult>
}

interface ContentCatalog {
  fun getPlaylists(progress: Progress?): Flow<List<CatalogPlaylist>>

  fun getRadioStations(progress: Progress?): Flow<List<CatalogStation>>
}

data class QueueItem(
  val title: String = "",
  val artist: String = "",
  val path: String = "",
  val position: Int = 0
)

interface PlaybackCatalog {
  fun getNowPlayingList(progress: Progress?): Flow<List<QueueItem>>

  suspend fun getCover(): String?

  suspend fun getTrackDetails(): TrackDetails
}
