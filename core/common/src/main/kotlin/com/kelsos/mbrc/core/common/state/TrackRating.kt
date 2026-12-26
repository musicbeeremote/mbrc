package com.kelsos.mbrc.core.common.state

import androidx.compose.runtime.Stable

@Stable
sealed interface StarRating {
  data object Unrated : StarRating
  data object Bomb : StarRating

  data class Stars(val value: Float) : StarRating {
    init {
      require(isValid(value))
    }

    companion object {
      private const val HALF_STEP = 0.5f
      private const val MAX_STARS = 5f

      internal fun isValid(value: Float): Boolean =
        value in HALF_STEP..MAX_STARS && value % HALF_STEP == 0f
    }
  }

  companion object {
    fun fromNumber(value: Float): StarRating? = when {
      value == 0f -> Bomb
      Stars.isValid(value) -> Stars(value)
      else -> null
    }
  }
}

/** A missing star rating is unavailable until the player reports a value or an explicit clear. */
@Stable
data class TrackRating(val lfmRating: LfmRating = LfmRating.Normal, val stars: StarRating? = null) {
  val rating: Float?
    get() = when (stars) {
      StarRating.Bomb -> 0f
      is StarRating.Stars -> stars.value
      StarRating.Unrated, null -> null
    }

  fun isFavorite(): Boolean = lfmRating == LfmRating.Loved

  fun isBomb(): Boolean = stars == StarRating.Bomb

  fun isUnrated(): Boolean = stars == StarRating.Unrated
}
