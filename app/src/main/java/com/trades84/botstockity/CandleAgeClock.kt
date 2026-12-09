package com.trades84.botstockity

import java.util.Calendar

/**
 * Umur candle berdasarkan jam perangkat (epoch millis).
 * Jam perangkat diasumsikan disinkronkan melalui pengaturan waktu jaringan Android.
 */
object CandleAgeClock {
    fun ageSeconds(epochMillis: Long, candlePeriodSeconds: Int): Int {
        val period = candlePeriodSeconds.coerceAtLeast(60)
        val calendar = Calendar.getInstance().apply { timeInMillis = epochMillis }
        val second = calendar.get(Calendar.SECOND)
        val minute = calendar.get(Calendar.MINUTE)
        val minutesPerCandle = (period / 60).coerceAtLeast(1)
        return Math.floorMod(minute, minutesPerCandle) * 60 + second
    }
}
