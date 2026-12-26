package com.kelsos.mbrc.feature.content.playlists

import com.kelsos.mbrc.core.common.catalog.CatalogPlaylist
import com.kelsos.mbrc.core.common.data.Mapper
import com.kelsos.mbrc.core.data.playlist.Playlist
import com.kelsos.mbrc.core.data.playlist.PlaylistEntity

object PlaylistEntityMapper : Mapper<PlaylistEntity, Playlist> {
  override fun map(from: PlaylistEntity): Playlist = Playlist(
    name = from.name,
    url = from.url,
    id = from.id
  )
}

object CatalogPlaylistMapper : Mapper<CatalogPlaylist, PlaylistEntity> {
  override fun map(from: CatalogPlaylist): PlaylistEntity = PlaylistEntity(
    name = from.name,
    url = from.id.value
  )
}

fun PlaylistEntity.toPlaylist(): Playlist = PlaylistEntityMapper.map(this)

fun CatalogPlaylist.toEntity(): PlaylistEntity = CatalogPlaylistMapper.map(this)
