package com.kelsos.mbrc.feature.library.tracks

import com.kelsos.mbrc.core.common.catalog.CatalogTrack
import com.kelsos.mbrc.core.common.data.Mapper
import com.kelsos.mbrc.core.data.library.track.Track
import com.kelsos.mbrc.core.data.library.track.TrackEntity
import java.util.regex.Pattern

object CatalogTrackMapper : Mapper<CatalogTrack, TrackEntity> {

  private val pattern = Pattern.compile(""".*(\d{4}).*""")
  private fun parseYear(year: String): String {
    val match = pattern.matcher(year)
    return if (match.find()) match.group(1).orEmpty() else ""
  }

  override fun map(from: CatalogTrack): TrackEntity = TrackEntity(
    artist = from.artist,
    title = from.title,
    src = from.src,
    trackno = from.trackno,
    disc = from.disc,
    albumArtist = from.albumArtist,
    album = from.album,
    genre = from.genre,
    year = from.year,
    sortableYear = parseYear(from.year)
  )
}

object TrackEntityMapper : Mapper<TrackEntity, Track> {
  override fun map(from: TrackEntity): Track = Track(
    artist = from.artist,
    title = from.title,
    src = from.src,
    trackno = from.trackno,
    disc = from.disc,
    albumArtist = from.albumArtist,
    album = from.album,
    genre = from.genre,
    year = from.year,
    id = from.id
  )
}

fun CatalogTrack.toEntity(): TrackEntity = CatalogTrackMapper.map(this)

fun TrackEntity.toTrack(): Track = TrackEntityMapper.map(this)
