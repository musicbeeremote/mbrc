package com.kelsos.mbrc.feature.library.data

import android.app.Application
import com.kelsos.mbrc.core.common.catalog.Artwork
import com.kelsos.mbrc.core.common.catalog.ArtworkRequest
import com.kelsos.mbrc.core.common.catalog.LibraryCatalog
import com.kelsos.mbrc.core.common.data.Progress
import com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers
import com.kelsos.mbrc.core.data.library.album.AlbumCover
import com.kelsos.mbrc.core.data.library.album.AlbumRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.buffer
import okio.sink
import timber.log.Timber

class CoverCache(
  private val albumRepository: AlbumRepository,
  private val libraryCatalog: LibraryCatalog,
  private val dispatchers: AppCoroutineDispatchers,
  app: Application
) {
  private val cache = File(app.cacheDir, "covers")

  init {
    if (!cache.exists()) {
      val isSuccess = cache.mkdir()
      Timber.v("Cover cache directory ${cache.absolutePath} created: $isSuccess")
    }
  }

  suspend fun cache(progress: Progress? = null) {
    val covers = getCachedCovers()
    fetchCovers(covers, progress)
  }

  private suspend fun getCachedCovers(): List<AlbumCover> = withContext(dispatchers.database) {
    val covers = albumRepository.getCovers()
    val albumCovers = mutableListOf<AlbumCover>()
    withContext(dispatchers.io) {
      val files = cache.listFiles().orEmpty()
        .asSequence()
        .filter { it.length() > 0 }
        .mapTo(HashSet()) { it.name }

      for (cover in covers) {
        if (cover.hash.isNullOrEmpty() || cover.key() in files) {
          albumCovers.add(cover)
        } else {
          albumCovers.add(cover.copy(hash = null))
        }
      }
    }
    albumCovers
  }

  private suspend fun fetchCovers(covers: List<AlbumCover>, progress: Progress?) {
    withContext(dispatchers.network) {
      val updated = mutableListOf<AlbumCover>()
      val requests = covers.map { it.toRequest() }
      libraryCatalog
        .getCovers(requests, progress)
        .onCompletion {
          finalizeUpdate(updated)
        }.collect { (payload, response) ->
          storeArtwork(response, payload.toAlbumCover(), updated)
        }
    }
  }

  private fun storeArtwork(
    response: Artwork,
    payload: AlbumCover,
    updated: MutableList<AlbumCover>
  ) {
    if (response !is Artwork.Available) return
    val bytes = response.encoded.decodeBase64() ?: return
    if (bytes.size == 0) return
    try {
      val file = File(cache, payload.key())
      val temp = File.createTempFile("cover-", ".tmp", cache)
      try {
        temp.sink().buffer().use { it.write(bytes) }
        if (!temp.renameTo(file)) throw IOException("Could not replace cover")
        updated.add(payload.copy(hash = response.hash))
      } finally {
        if (temp.exists() && !temp.delete()) Timber.w("Could not remove temporary cover")
      }
    } catch (e: IOException) {
      Timber.e(e, "Could not save cover for $payload")
    }
  }

  private suspend fun finalizeUpdate(updated: List<AlbumCover>) {
    Timber.v("Updated covers for ${updated.size} albums")
    withContext(dispatchers.database) {
      albumRepository.updateCovers(updated)
    }
    val storedCovers = albumRepository.getCovers().mapTo(HashSet()) { it.key() }
    val coverFiles = cache.listFiles()
    if (coverFiles != null) {
      val notInDb = coverFiles.filter { it.nameWithoutExtension !in storedCovers }
      Timber.v("deleting ${notInDb.size} covers no longer in db")
      for (file in notInDb) {
        runCatching { file.delete() }
      }
    }
  }

  private fun AlbumCover.toRequest(): ArtworkRequest = ArtworkRequest(artist, album, hash)

  private fun ArtworkRequest.toAlbumCover(): AlbumCover = AlbumCover(artist, album, hash)
}
