package ru.waybill

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

fun fmtDate(ms: Long): String = SimpleDateFormat("dd.MM.yyyy", Locale("ru")).format(Date(ms))
fun fmtDateFile(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale("ru")).format(Date(ms))

fun fmtKm(km: Double): String {
    val r = km.roundToInt()
    return if (abs(km - r) < 0.05) r.toString() else String.format(Locale.US, "%.1f", km)
}

fun fmtMoney(v: Double): String = String.format(Locale.US, "%.2f", v).replace('.', ',')

fun fmtNum(v: Double): String {
    val r = kotlin.math.round(v * 100) / 100.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString().replace('.', ',')
}

fun parseNum(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

fun dayStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

fun weekStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = dayStart(ms)
    firstDayOfWeek = Calendar.MONDAY
    set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
}.timeInMillis

fun monthStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = dayStart(ms)
    set(Calendar.DAY_OF_MONTH, 1)
}.timeInMillis
