package com.kelsos.mbrc.core.common.state

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrackRatingTest {

  @Test
  fun `isFavorite returns true when lfmRating is Loved`() {
    val rating = TrackRating(lfmRating = LfmRating.Loved, stars = StarRating.Stars(3.5f))

    assertThat(rating.isFavorite()).isTrue()
  }

  @Test
  fun `isFavorite returns false when lfmRating is Normal`() {
    val rating = TrackRating(lfmRating = LfmRating.Normal, stars = StarRating.Stars(5.0f))

    assertThat(rating.isFavorite()).isFalse()
  }

  @Test
  fun `isFavorite returns false when lfmRating is Banned`() {
    val rating = TrackRating(lfmRating = LfmRating.Banned, stars = StarRating.Stars(1.0f))

    assertThat(rating.isFavorite()).isFalse()
  }

  @Test
  fun `isBomb returns true when rating is zero`() {
    val rating = TrackRating(stars = StarRating.Bomb)

    assertThat(rating.isBomb()).isTrue()
  }

  @Test
  fun `isBomb returns false when rating is explicitly cleared`() {
    val rating = TrackRating(stars = StarRating.Unrated)

    assertThat(rating.isBomb()).isFalse()
  }

  @Test
  fun `isBomb returns false when rating is positive`() {
    val rating = TrackRating(stars = StarRating.Stars(2.5f))

    assertThat(rating.isBomb()).isFalse()
  }

  @Test
  fun `isBomb returns false when rating is half star`() {
    val rating = TrackRating(stars = StarRating.Stars(0.5f))

    assertThat(rating.isBomb()).isFalse()
  }

  @Test
  fun `isUnrated returns true when rating is explicitly cleared`() {
    val rating = TrackRating(stars = StarRating.Unrated)

    assertThat(rating.isUnrated()).isTrue()
  }

  @Test
  fun `isUnrated returns false when rating is zero (bomb)`() {
    val rating = TrackRating(stars = StarRating.Bomb)

    assertThat(rating.isUnrated()).isFalse()
  }

  @Test
  fun `isUnrated returns false when rating is positive`() {
    val rating = TrackRating(stars = StarRating.Stars(4.0f))

    assertThat(rating.isUnrated()).isFalse()
  }

  @Test
  fun `an unavailable rating is distinct from an explicit clear`() {
    val rating = TrackRating()

    assertThat(rating.lfmRating).isEqualTo(LfmRating.Normal)
    assertThat(rating.rating).isNull()
    assertThat(rating.isFavorite()).isFalse()
    assertThat(rating.isBomb()).isFalse()
    assertThat(rating.isUnrated()).isFalse()
    assertThat(rating.stars).isNull()
    assertThat(rating).isNotEqualTo(TrackRating(stars = StarRating.Unrated))
  }

  @Test
  fun `TrackRating with half star rating is not bomb and not unrated`() {
    val rating = TrackRating(stars = StarRating.Stars(2.5f))

    assertThat(rating.isBomb()).isFalse()
    assertThat(rating.isUnrated()).isFalse()
  }

  @Test
  fun `TrackRating with max rating is not bomb and not unrated`() {
    val rating = TrackRating(stars = StarRating.Stars(5.0f))

    assertThat(rating.isBomb()).isFalse()
    assertThat(rating.isUnrated()).isFalse()
  }

  @Test
  fun `only half steps from half a star through five stars are valid`() {
    for (step in 1..10) {
      val value = step / 2f
      assertThat(StarRating.fromNumber(value)).isEqualTo(StarRating.Stars(value))
    }
    assertThat(StarRating.fromNumber(0f)).isEqualTo(StarRating.Bomb)
    for (value in listOf(-0.5f, 0.25f, 4.75f, 5.5f, Float.NaN, Float.POSITIVE_INFINITY)) {
      assertThat(StarRating.fromNumber(value)).isNull()
      assertThat(runCatching { StarRating.Stars(value) }.exceptionOrNull())
        .isInstanceOf(IllegalArgumentException::class.java)
    }
  }
}
