package ru.waybill

import android.content.Context

data class Prefs(
    val org: String = "ИП Малюкеева Е.О.",
    val car: String = "NISSAN SUNNY",
    val plate: String = "О 782 КА 154",
    val driver: String = "Вольф Дмитрий Павлович",
    val driverShort: String = "Вольф Д.П.",
    val fuel: String = "АИ Кол 92",
    val checker: String = "Шевчуков В.Н.",
    val baseAddress: String = "ули Кирова 18",
    val city: String = "Омск"
) {
    companion object {
        private fun sp(ctx: Context) = ctx.getSharedPreferences("waybill", Context.MODE_PRIVATE)

        fun load(ctx: Context): Prefs = sp(ctx).let { p ->
            Prefs(
                org = p.getString("org", "ИП Малюкеева Е.О.") ?: "",
                car = p.getString("car", "NISSAN SUNNY") ?: "",
                plate = p.getString("plate", "О 782 КА 154") ?: "",
                driver = p.getString("driver", "Вольф Дмитрий Павлович") ?: "",
                driverShort = p.getString("driverShort", "Вольф Д.П.") ?: "",
                fuel = p.getString("fuel", "АИ Кол 92") ?: "",
                checker = p.getString("checker", "Шевчуков В.Н.") ?: "",
                baseAddress = p.getString("baseAddress", "ули Кирова 18") ?: "",
                city = p.getString("city", "Омск") ?: ""
            )
        }

        fun save(ctx: Context, v: Prefs) = sp(ctx).edit().apply {
            putString("org", v.org); putString("car", v.car); putString("plate", v.plate)
            putString("driver", v.driver); putString("driverShort", v.driverShort)
            putString("fuel", v.fuel); putString("checker", v.checker)
            putString("baseAddress", v.baseAddress); putString("city", v.city)
        }.apply()
    }
}
