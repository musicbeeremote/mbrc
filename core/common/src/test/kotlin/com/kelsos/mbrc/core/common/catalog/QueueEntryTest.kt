package com.kelsos.mbrc.core.common.catalog

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class QueueEntryTest {
  @Test
  fun positionsCannotOverflowOrReferToNegativeSlots() {
    for (index in listOf(-1, Int.MIN_VALUE, Int.MAX_VALUE)) {
      assertThat(runCatching { QueueEntry(index) }.isFailure).isTrue()
      assertThat(runCatching { FinalIndex(index) }.isFailure).isTrue()
    }
    for (index in listOf(0, 1, Int.MAX_VALUE - 1)) {
      assertThat(QueueEntry(index).position).isEqualTo(index + 1)
      assertThat(FinalIndex(index).position).isEqualTo(index + 1)
    }
  }
}
