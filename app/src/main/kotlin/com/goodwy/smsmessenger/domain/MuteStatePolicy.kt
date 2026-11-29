package com.goodwy.smsmessenger.domain

enum class MuteOption {
    UNMUTE,
    ONE_HOUR,
    EIGHT_HOURS,
    ONE_DAY,
    FOREVER
}

object MuteStatePolicy {
    const val NOT_MUTED: Long = 0L
    const val MUTED_FOREVER: Long = Long.MAX_VALUE
    const val ONE_HOUR_MILLIS: Long = 60L * 60L * 1000L
    const val EIGHT_HOURS_MILLIS: Long = 8L * ONE_HOUR_MILLIS
    const val ONE_DAY_MILLIS: Long = 24L * ONE_HOUR_MILLIS

    fun computeMutedUntil(option: MuteOption, nowMillis: Long = System.currentTimeMillis()): Long {
        return when (option) {
            MuteOption.UNMUTE -> NOT_MUTED
            MuteOption.ONE_HOUR -> nowMillis + ONE_HOUR_MILLIS
            MuteOption.EIGHT_HOURS -> nowMillis + EIGHT_HOURS_MILLIS
            MuteOption.ONE_DAY -> nowMillis + ONE_DAY_MILLIS
            MuteOption.FOREVER -> MUTED_FOREVER
        }
    }

    fun isMuted(mutedUntil: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (mutedUntil == NOT_MUTED) return false
        if (mutedUntil == MUTED_FOREVER) return true
        return mutedUntil > nowMillis
    }

    fun isMutedForever(mutedUntil: Long): Boolean {
        return mutedUntil == MUTED_FOREVER
    }

    fun remainingMillis(mutedUntil: Long, nowMillis: Long = System.currentTimeMillis()): Long {
        if (!isMuted(mutedUntil, nowMillis)) return 0L
        if (mutedUntil == MUTED_FOREVER) return MUTED_FOREVER
        return (mutedUntil - nowMillis).coerceAtLeast(0L)
    }
}
