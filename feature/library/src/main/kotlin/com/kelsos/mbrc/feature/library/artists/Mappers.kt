package com.kelsos.mbrc.feature.library.artists

import com.kelsos.mbrc.core.common.catalog.CatalogArtist
import com.kelsos.mbrc.core.common.data.Mapper
import com.kelsos.mbrc.core.data.library.artist.Artist
import com.kelsos.mbrc.core.data.library.artist.ArtistEntity

object CatalogArtistMapper : Mapper<CatalogArtist, ArtistEntity> {
  override fun map(from: CatalogArtist): ArtistEntity = ArtistEntity(from.artist)
}

object ArtistEntityMapper : Mapper<ArtistEntity, Artist> {
  override fun map(from: ArtistEntity): Artist = Artist(
    id = from.id,
    artist = from.artist
  )
}

fun CatalogArtist.toEntity(): ArtistEntity = CatalogArtistMapper.map(this)

fun ArtistEntity.toArtist(): Artist = ArtistEntityMapper.map(this)
