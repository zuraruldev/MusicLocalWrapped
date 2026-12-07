package com.zuraruldev.mikusongstracker.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Mid-December unlock rules for annual Wrapped recaps.
 *
 * Past years are always unlocked, future years remain locked, and the current year unlocks
 * on December 15 unless the user enables early preview in Settings.
 */
object WrappedUnlockPolicy {
    const val UNLOCK_MONTH = 12
    const val UNLOCK_DAY = 15

    fun isUnlocked(
        targetYear: Int,
        today: LocalDate,
        previewEarly: Boolean,
    ): Boolean =
        when {
            targetYear < today.year -> true
            targetYear > today.year -> false
            else -> previewEarly || !today.isBefore(LocalDate.of(targetYear, UNLOCK_MONTH, UNLOCK_DAY))
        }

    fun daysUntilUnlock(
        targetYear: Int,
        today: LocalDate,
    ): Int {
        if (targetYear < today.year) return 0
        val unlockDate = LocalDate.of(targetYear, UNLOCK_MONTH, UNLOCK_DAY)
        return ChronoUnit.DAYS.between(today, unlockDate)
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()
    }
}
