package com.kelsos.mbrc.core.networking

import com.kelsos.mbrc.core.common.catalog.Artwork
import com.kelsos.mbrc.core.common.catalog.ArtworkRequest
import com.kelsos.mbrc.core.common.catalog.ArtworkResult
import com.kelsos.mbrc.core.common.catalog.CatalogAlbum
import com.kelsos.mbrc.core.common.catalog.CatalogArtist
import com.kelsos.mbrc.core.common.catalog.CatalogGenre
import com.kelsos.mbrc.core.common.catalog.CatalogPlaylist
import com.kelsos.mbrc.core.common.catalog.CatalogStation
import com.kelsos.mbrc.core.common.catalog.CatalogTrack
import com.kelsos.mbrc.core.common.catalog.ContentCatalog
import com.kelsos.mbrc.core.common.catalog.LibraryCatalog
import com.kelsos.mbrc.core.common.catalog.PlaybackCatalog
import com.kelsos.mbrc.core.common.catalog.PlaylistId
import com.kelsos.mbrc.core.common.catalog.QueueItem
import com.kelsos.mbrc.core.common.catalog.StationSource
import com.kelsos.mbrc.core.common.data.Progress
import com.kelsos.mbrc.core.networking.api.ContentApi
import com.kelsos.mbrc.core.networking.api.LibraryApi
import com.kelsos.mbrc.core.networking.api.PlaybackApi
import com.kelsos.mbrc.core.networking.dto.AlbumCoverDto
import com.kelsos.mbrc.core.networking.dto.CoverDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal fun <T, R> Flow<List<T>>.mapPages(transform: (T) -> R): Flow<List<R>> =
  map { page -> page.map(transform) }

class LegacyLibraryCatalog(private val api: LibraryApi) : LibraryCatalog {
  override fun getAlbums(progress: Progress?) = api.getAlbums(progress).mapPages {
    CatalogAlbum(it.artist, it.album, it.count)
  }

  override fun getArtists(progress: Progress?) = api.getArtists(progress).mapPages {
    CatalogArtist(it.artist, it.count)
  }

  override fun getGenres(progress: Progress?) = api.getGenres(progress).mapPages {
    CatalogGenre(it.genre, it.count)
  }

  override fun getTracks(progress: Progress?) = api.getTracks(progress).mapPages {
    CatalogTrack(
      it.artist,
      it.title,
      it.src,
      it.trackno,
      it.disc,
      it.albumArtist,
      it.album,
      it.genre,
      it.year
    )
  }

  override fun getCovers(covers: List<ArtworkRequest>, progress: Progress?): Flow<ArtworkResult> {
    val requests = covers.map { AlbumCoverDto(it.artist, it.album, it.hash) }
    return api.getCovers(requests, progress).map { (request, response) ->
      val album = ArtworkRequest(request.artist, request.album, request.hash)
      ArtworkResult(album, response.toArtwork())
    }
  }

  private fun CoverDto.toArtwork(): Artwork = when {
    status == ApiStatus.NOT_MODIFIED -> Artwork.Unchanged

    status == ApiStatus.SUCCESS && !cover.isNullOrEmpty() && !hash.isNullOrEmpty() ->
      Artwork.Available(cover, hash)

    else -> Artwork.Missing
  }
}

class LegacyContentCatalog(private val api: ContentApi) : ContentCatalog {
  override fun getPlaylists(progress: Progress?) = api.getPlaylists(progress).mapPages {
    CatalogPlaylist(it.name, PlaylistId(it.url))
  }

  override fun getRadioStations(progress: Progress?) = api.getRadioStations(progress).mapPages {
    CatalogStation(it.name, StationSource(it.url))
  }
}

class LegacyPlaybackCatalog(private val api: PlaybackApi) : PlaybackCatalog {
  override fun getNowPlayingList(progress: Progress?) = api.getNowPlayingList(progress).mapPages {
    QueueItem(it.title, it.artist, it.path, it.position)
  }

  override suspend fun getCover(): String? = api.getCover().cover

  override suspend fun getTrackDetails() = api.getTrackDetails().toTrackDetails()
}
