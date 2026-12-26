package com.kelsos.mbrc.feature.library.genres

import com.kelsos.mbrc.core.common.catalog.CatalogGenre
import com.kelsos.mbrc.core.common.data.Mapper
import com.kelsos.mbrc.core.data.library.genre.Genre
import com.kelsos.mbrc.core.data.library.genre.GenreEntity

object CatalogGenreMapper : Mapper<CatalogGenre, GenreEntity> {
  override fun map(from: CatalogGenre): GenreEntity = GenreEntity(from.genre)
}

object GenreEntityMapper : Mapper<GenreEntity, Genre> {
  override fun map(from: GenreEntity): Genre = Genre(
    genre = from.genre,
    id = from.id
  )
}

fun CatalogGenre.toEntity(): GenreEntity = CatalogGenreMapper.map(this)

fun GenreEntity.toGenre(): Genre = GenreEntityMapper.map(this)
