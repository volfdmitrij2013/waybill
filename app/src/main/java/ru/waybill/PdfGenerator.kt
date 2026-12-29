package ru.waybill

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

object PdfGenerator {
    private const val W = 595            // A4, 72 dpi
    private const val H = 842
    private const val L = 40f
    private const val R = 555f
    private const val BOTTOM = 780f
    private val xs = floatArrayOf(40f, 105f, 285f, 465f, 555f)   // № | отправление | назначение | км

    private val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    private fun paint(size: Float, isBold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (isBold) bold else regular
            textSize = size
            color = Color.BLACK
            textAlign = align
        }

    private val stroke = Paint().apply {
        color = Color.BLACK
        strokeWidth = 0.6f
        style = Paint.Style.STROKE
    }

    private class Sheet(private val doc: PdfDocument) {
        private var page: PdfDocument.Page? = null
        var canvas = Canvas()
        var y = 0f
        var pageNo = 0

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            canvas = page!!.canvas
            y = 0f
        }

        fun close() {
            page?.let { doc.finishPage(it) }
            page = null
        }
    }

    fun build(shift: ShiftEntity, trips: List<TripEntity>, p: Prefs, file: File) {
        val doc = PdfDocument()
        val s = Sheet(doc)
        val cell = paint(8f)
        val center = paint(8f, false, Paint.Align.CENTER)

        s.newPage()
        header(s, shift, p)
        tableHeader(s)
        trips.forEachIndexed { i, t ->
            if (s.y + 40f > BOTTOM) { s.newPage(); tableHeader(s) }
            tableRow(
                s, i + 1,
                listOf(t.orderNo, AddressNorm.short(t.fromText), AddressNorm.short(t.toText), fmtKm(t.km)),
                cell, center
            )
        }
        var n = trips.size + 1
        while (n <= 12 && s.y + 20f < BOTTOM - 90f) {
            tableRow(s, n, listOf("", "", "", ""), cell, center)
            n++
        }
        footer(s, shift, trips, p)

        s.close()
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
    }

    private fun header(s: Sheet, shift: ShiftEntity, p: Prefs) {
        val c = s.canvas
        c.drawText("ПУТЕВОЙ ЛИСТ ЛЕГКОВОГО АВТОМОБИЛЯ", W / 2f, 62f, paint(12f, true, Paint.Align.CENTER))

        val cal = Calendar.getInstance().apply { timeInMillis = shift.date }
        val months = arrayOf(
            "января", "февраля", "марта", "апреля", "мая", "июня",
            "июля", "августа", "сентября", "октября", "ноября", "декабря"
        )
        val date = "« ${cal.get(Calendar.DAY_OF_MONTH)} »   ${months[cal.get(Calendar.MONTH)]}   ${cal.get(Calendar.YEAR)} г."
        c.drawText(date, W / 2f, 84f, paint(11f, false, Paint.Align.CENTER))

        var y = 120f
        y = field(c, y, "Организация", p.org)
        y = field(c, y, "Марка автомобиля", p.car)
        y = field(c, y, "Государственный номерной знак", p.plate)
        y = field(c, y, "Водитель", p.driver)
        c.drawText("(фамилия, имя, отчество)", L + 110f, y - 3f, paint(6.5f))

        y += 20f
        c.drawText("Автомобиль в технически исправном состоянии", L, y, paint(8.5f))
        c.drawText("Горючее  ${p.fuel}", 340f, y, paint(8.5f))
        y += 12f
        c.drawText("Принял водитель", L, y, paint(8.5f))
        c.drawLine(L + 78f, y + 2f, 300f, y + 2f, stroke)
        c.drawText(p.driverShort, L + 90f, y, paint(9f))
        c.drawText("подпись", L + 170f, y + 9f, paint(6.5f))

        y += 28f
        c.drawText("Время выезда, ч. мин.", L, y, paint(8.5f))
        c.drawLine(L + 108f, y + 2f, 240f, y + 2f, stroke)
        c.drawText(shift.departTime, L + 125f, y, paint(10f, true))
        c.drawText("Показания спидометра начальные, км", 262f, y, paint(8.5f))
        c.drawLine(452f, y + 2f, R, y + 2f, stroke)
        c.drawText(shift.odometerStart.toString(), 465f, y, paint(10f, true))

        y += 14f
        c.drawText("Время возвращения, ч. мин.", L, y, paint(8.5f))
        c.drawLine(L + 125f, y + 2f, 240f, y + 2f, stroke)
        c.drawText(shift.returnTime, L + 140f, y, paint(10f, true))

        s.y = y + 16f
    }

    private fun field(c: Canvas, y: Float, label: String, value: String): Float {
        val pl = paint(9f)
        c.drawText(label, L, y, pl)
        val x0 = L + pl.measureText(label) + 6f
        c.drawLine(x0, y + 2f, R, y + 2f, stroke)
        c.drawText(value, x0 + 10f, y, paint(10.5f, true))
        return y + 26f
    }

    private fun tableHeader(s: Sheet) {
        val c = s.canvas
        val y0 = s.y
        val h = 28f
        c.drawRect(RectF(L, y0, R, y0 + h), stroke)
        for (i in 1..3) c.drawLine(xs[i], y0, xs[i], y0 + h, stroke)
        c.drawLine(xs[1], y0 + 14f, xs[3], y0 + 14f, stroke)

        fun center(text: String, x: Float, y: Float, size: Float) =
            c.drawText(text, x, y, paint(size, false, Paint.Align.CENTER))

        center("Номер по", (xs[0] + xs[1]) / 2, y0 + 11f, 7.5f)
        center("порядку", (xs[0] + xs[1]) / 2, y0 + 23f, 7.5f)
        center("Место", (xs[1] + xs[3]) / 2, y0 + 10f, 8.5f)
        center("Отправления", (xs[1] + xs[2]) / 2, y0 + 24f, 8f)
        center("Назначения", (xs[2] + xs[3]) / 2, y0 + 24f, 8f)
        center("Пройдено,", (xs[3] + xs[4]) / 2, y0 + 11f, 7.5f)
        center("км", (xs[3] + xs[4]) / 2, y0 + 23f, 7.5f)
        s.y = y0 + h
    }

    private fun tableRow(s: Sheet, n: Int, cells: List<String>, cell: Paint, center: Paint) {
        val wrapped = cells.mapIndexed { i, t -> wrap(t, cell, xs[i + 1] - xs[i] - 6f) }
        val h = max(18f, wrapped.maxOf { it.size } * 9.5f + 6f)
        val y0 = s.y
        val c = s.canvas
        c.drawRect(RectF(L, y0, R, y0 + h), stroke)
        for (i in 1..3) c.drawLine(xs[i], y0, xs[i], y0 + h, stroke)
        wrapped.forEachIndexed { i, lines ->
            lines.forEachIndexed { j, line ->
                val baseline = y0 + 11f + j * 9.5f
                if (i == 0 || i == 3)
                    c.drawText(line, (xs[i] + xs[i + 1]) / 2, baseline, center)
                else
                    c.drawText(line, xs[i] + 3f, baseline, cell)
            }
        }
        s.y = y0 + h
    }

    private fun footer(s: Sheet, shift: ShiftEntity, trips: List<TripEntity>, p: Prefs) {
        if (s.y + 80f > H - 45f) s.newPage()
        val c = s.canvas
        val total = trips.sumOf { it.km }
        var y = s.y + 20f

        c.drawText("Результат работы автомобиля за смену", L, y, paint(8.5f))
        c.drawText("пройдено, км", L, y + 11f, paint(8.5f))
        c.drawRect(RectF(L + 80f, y - 4f, L + 130f, y + 18f), stroke)
        c.drawText(fmtKm(total), L + 105f, y + 11f, paint(12f, true, Paint.Align.CENTER))

        c.drawText("Показания спидометра при возвращении, км", 240f, y, paint(8.5f))
        c.drawLine(455f, y + 2f, R, y + 2f, stroke)
        c.drawText((shift.odometerStart + total.roundToInt()).toString(), 465f, y, paint(11f, true))

        y += 50f
        c.drawText("Проверил", L, y, paint(8.5f))
        c.drawLine(L + 45f, y + 2f, 300f, y + 2f, stroke)
        c.drawText(p.checker, L + 55f, y, paint(9f))
    }

    /** Перенос по словам; слишком длинное слово режется по символам. */
    private fun wrap(text: String, p: Paint, maxW: Float): List<String> {
        if (text.isBlank()) return listOf("")
        val out = mutableListOf<String>()
        var cur = ""
        for (word in text.split(' ')) {
            var w = word
            while (p.measureText(w) > maxW && w.length > 1) {
                var cut = w.length - 1
                while (cut > 1 && p.measureText(w.substring(0, cut)) > maxW) cut--
                out += w.substring(0, cut)
                w = w.substring(cut)
            }
            val t = if (cur.isEmpty()) w else "$cur $w"
            if (p.measureText(t) <= maxW) {
                cur = t
            } else {
                if (cur.isNotEmpty()) out += cur
                cur = w
            }
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }
}
