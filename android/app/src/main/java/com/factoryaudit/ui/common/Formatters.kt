package com.factoryaudit.ui.common

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Device-locale-aware date, timestamp, and numeric formatters shared across all screens.
 */
object Formatters {

    fun formatInt(value: Int, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value)

    fun formatPercent(processed: Int, sent: Int, locale: Locale = Locale.getDefault()): String {
        val ratio = if (sent <= 0) 0.0 else (processed.toDouble() / sent.toDouble()).coerceIn(0.0, 1.0)
        return NumberFormat.getPercentInstance(locale).apply {
            maximumFractionDigits = 0
        }.format(ratio)
    }

    fun formatDate(
        epochMillis: Long,
        locale: Locale = Locale.getDefault(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        return Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDate().format(formatter)
    }

    fun formatDateTime(
        epochMillis: Long,
        locale: Locale = Locale.getDefault(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale)
        return Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(formatter)
    }

    fun formatUtcDate(
        utcMillis: Long,
        locale: Locale = Locale.getDefault(),
    ): String = formatDate(
        epochMillis = utcMillis,
        locale = locale,
        zoneId = ZoneId.of("UTC"),
    )
}
