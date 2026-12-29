package ru.waybill

import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.io.File

class Repo private constructor(private val ctx: Context) {
    private val dao = AppDb.get(ctx).dao()

    companion object {
        @Volatile private var inst: Repo? = null
        fun get(ctx: Context): Repo = inst ?: synchronized(this) {
            inst ?: Repo(ctx.applicationContext).also { inst = it }
        }
    }

    private data class KmCalc(val km: Double, val manual: Boolean, val reason: String = "")

    fun openShift(): Flow<ShiftEntity?> = dao.openShift()
    fun shift(id: Long): Flow<ShiftEntity?> = dao.shift(id)
    fun shiftSummaries(): Flow<List<ShiftSummary>> = dao.shiftSummaries()
    fun allTrips(): Flow<List<TripWithDate>> = dao.allTrips()
    fun kmRows(): Flow<List<KmRow>> = dao.kmRows()
    fun fuel(): Flow<List<FuelEntity>> = dao.fuel()
    fun trips(shiftId: Long): Flow<List<TripEntity>> = dao.trips(shiftId)

    suspend fun newShift(): Long = dao.insertShift(ShiftEntity(date = System.currentTimeMillis()))
    suspend fun updateShift(s: ShiftEntity) = dao.updateShift(s)
    suspend fun closeShift(s: ShiftEntity) = dao.updateShift(s.copy(closed = true))
    suspend fun reopenShift(s: ShiftEntity) = dao.updateShift(s.copy(closed = false))
    suspend fun deleteTrip(t: TripEntity) = dao.deleteTrip(t)

    /** Добавить заявку, считанную с экрана. Возвращает текст для уведомления. */
    suspend fun addOrder(orderNo: String, addressRaw: String): String {
        val prefs = Prefs.load(ctx)
        var sh = dao.openShiftNow()
        if (sh == null) {
            newShift()
            sh = dao.openShiftNow()
        }
        if (sh == null) return "Не удалось открыть смену"
        val list = dao.tripsNow(sh.id)
        val fromRaw = list.lastOrNull { it.toText.isNotBlank() }?.toText ?: prefs.baseAddress
        if (fromRaw.isBlank()) return "Не задан адрес базы — заполните в Настройках"
        if (addressRaw.isBlank()) return "Пустой адрес"
        val from = ensureAddress(fromRaw)
        val to = ensureAddress(addressRaw)
        val c = distanceKm(from, to)
        dao.insertTrip(
            TripEntity(
                shiftId = sh.id, orderNo = orderNo,
                fromText = from.raw, toText = to.raw,
                fromId = from.id, toId = to.id,
                km = c.km, kmManual = c.manual, position = list.size
            )
        )
        val total = dao.tripsNow(sh.id).sumOf { it.km }
        return if (c.manual)
            "№ $orderNo: ${AddressNorm.short(to.raw)} — км не определены (${c.reason}). Введите вручную"
        else
            "№ $orderNo: ${AddressNorm.short(to.raw)} — ${fmtKm(c.km)} км (итого ${fmtKm(total)})"
    }

    /** Пустая строка для ручного ввода заявки. */
    suspend fun addBlankTrip(shiftId: Long): Long {
        val list = dao.tripsNow(shiftId)
        val fromRaw = list.lastOrNull { it.toText.isNotBlank() }?.toText ?: Prefs.load(ctx).baseAddress
        return dao.insertTrip(
            TripEntity(
                shiftId = shiftId, orderNo = "",
                fromText = fromRaw, toText = "",
                fromId = 0, toId = 0,
                km = 0.0, kmManual = true, position = list.size
            )
        )
    }

    /** Последняя строка: возврат на базу. */
    suspend fun addReturnToBase(shiftId: Long): String {
        val shift = dao.shiftNow(shiftId) ?: return "Смена не найдена"
        if (shift.closed) return "Смена закрыта"
        val list = dao.tripsNow(shiftId)
        val last = list.lastOrNull { it.toText.isNotBlank() } ?: return "Сначала добавьте заявки"
        val baseRaw = Prefs.load(ctx).baseAddress
        if (baseRaw.isBlank()) return "Не задан адрес базы"
        val from = ensureAddress(last.toText)
        val to = ensureAddress(baseRaw)
        val c = distanceKm(from, to)
        dao.insertTrip(
            TripEntity(
                shiftId = shiftId, orderNo = "",
                fromText = from.raw, toText = to.raw,
                fromId = from.id, toId = to.id,
                km = c.km, kmManual = c.manual, position = list.size
            )
        )
        return if (c.manual) "Возврат на базу: км не определены (${c.reason})"
        else "Возврат на базу: ${fmtKm(c.km)} км"
    }

    /** Пересчитать км по маршруту, сбросив кэш для пары адресов. */
    suspend fun recomputeTrip(t: TripEntity): String {
        if (t.fromText.isBlank() || t.toText.isBlank()) return "Заполните оба адреса"
        val from = ensureAddress(t.fromText)
        val to = ensureAddress(t.toText)
        dao.deleteDistanceBoth(from.id, to.id)
        val c = distanceKm(from, to)
        dao.updateTrip(
            t.copy(
                fromId = from.id, toId = to.id,
                fromText = from.raw, toText = to.raw,
                km = c.km, kmManual = c.manual
            )
        )
        return if (c.manual) "Не рассчитано: ${c.reason}" else "Рассчитано: ${fmtKm(c.km)} км"
    }

    /** Правка строки. Изменённый вручную километраж запоминается для пары адресов. */
    suspend fun saveTrip(t: TripEntity): String {
        val old = dao.trip(t.id) ?: return ""
        if (t.fromText.isBlank() || t.toText.isBlank()) return "Заполните оба адреса"
        val from = ensureAddress(t.fromText)
        val to = ensureAddress(t.toText)
        var n = t.copy(fromId = from.id, toId = to.id, fromText = from.raw, toText = to.raw)
        val now = System.currentTimeMillis()
        val addrChanged = from.id != old.fromId || to.id != old.toId
        var msg = "Сохранено"
        if (t.km != old.km) {
            if (from.id != to.id) {
                dao.upsertDistance(DistanceEntity(from.id, to.id, n.km, "manual", now))
                dao.upsertDistance(DistanceEntity(to.id, from.id, n.km, "manual", now))
            }
            n = n.copy(kmManual = false)
            msg = "Сохранено: ${fmtKm(n.km)} км"
        } else if (addrChanged) {
            val c = distanceKm(from, to)
            n = n.copy(km = c.km, kmManual = c.manual)
            msg = if (c.manual) "Км не определены: ${c.reason}" else "Рассчитано: ${fmtKm(c.km)} км"
        }
        dao.updateTrip(n)
        return msg
    }

    suspend fun addFuel(date: Long, liters: Double, price: Double): String {
        if (liters <= 0.0 || price <= 0.0) return "Укажите литры и цену"
        val total = liters * price
        dao.insertFuel(FuelEntity(date = date, liters = liters, pricePerLiter = price, total = total))
        return "Заправка: ${fmtNum(liters)} л на ${fmtMoney(total)} ₽"
    }

    suspend fun deleteFuel(f: FuelEntity) = dao.deleteFuel(f)

    suspend fun exportPdf(shift: ShiftEntity, trips: List<TripEntity>): File {
        val dir = File(ctx.getExternalFilesDir(null), "waybills").apply { mkdirs() }
        val file = File(dir, "putevoy_${fmtDateFile(shift.date)}.pdf")
        PdfGenerator.build(shift, trips, Prefs.load(ctx), file)
        return file
    }

    private suspend fun ensureAddress(raw: String): AddressEntity {
        val text = raw.trim()
        val k = AddressNorm.key(text).ifBlank { "x${text.hashCode()}" }
        dao.findAddress(k)?.let { return it }
        val id = dao.insertAddress(AddressEntity(raw = text, normKey = k))
        if (id == -1L) dao.findAddress(k)?.let { return it }
        return AddressEntity(id = if (id == -1L) 0 else id, raw = text, normKey = k)
    }

    private suspend fun distanceKm(from: AddressEntity, to: AddressEntity): KmCalc {
        if (from.id == to.id) return KmCalc(0.0, false)
        dao.findDistance(from.id, to.id)?.let { return KmCalc(it.km, false) }
        val a = coords(from) ?: return KmCalc(0.0, true, "адрес «${AddressNorm.short(from.raw)}» не найден на карте")
        val b = coords(to) ?: return KmCalc(0.0, true, "адрес «${AddressNorm.short(to.raw)}» не найден на карте")
        val km = Geo(Prefs.load(ctx).city).routeKm(a, b) ?: return KmCalc(0.0, true, "сервис маршрутов недоступен")
        val now = System.currentTimeMillis()
        dao.upsertDistance(DistanceEntity(from.id, to.id, km, "osrm", now))
        dao.upsertDistance(DistanceEntity(to.id, from.id, km, "osrm", now))
        return KmCalc(km, false)
    }

    private suspend fun coords(a: AddressEntity): Pair<Double, Double>? {
        if (a.lat != null && a.lon != null) return a.lat to a.lon
        val g = Geo(Prefs.load(ctx).city)
        val short = AddressNorm.short(a.raw)
        val p = g.geocode(short) ?: (if (short != a.raw) g.geocode(a.raw) else null) ?: return null
        dao.setCoords(a.id, p.first, p.second)
        return p
    }
}
