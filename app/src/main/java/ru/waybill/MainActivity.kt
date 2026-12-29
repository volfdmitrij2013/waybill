@file:OptIn(ExperimentalMaterial3Api::class)

package ru.waybill

import android.Manifest
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { App(Repo.get(this)) }
    }
}

@Composable
fun App(repo: Repo) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selShift by rememberSaveable { mutableStateOf(-1L) }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                    val titles = listOf("Смена", "Смены", "Путевые", "Статистика", "Настройки")
                    titles.forEachIndexed { i, t ->
                        Tab(
                            selected = tab == i,
                            onClick = { tab = i },
                            text = { Text(t, maxLines = 1) }
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding()) {
                    when (tab) {
                        0 -> ShiftScreen(repo, selShift) { id -> selShift = id }
                        1 -> HistoryScreen(repo) { id -> selShift = id; tab = 0 }
                        2 -> TripsScreen(repo) { id -> selShift = id; tab = 0 }
                        3 -> StatsScreen(repo)
                        else -> SettingsScreen()
                    }
                }
            }
        }
    }
}

@Composable
fun ShiftScreen(repo: Repo, selectedId: Long, onSelect: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shiftFlow = remember(selectedId) {
        if (selectedId >= 0) repo.shift(selectedId) else repo.openShift()
    }
    val shift by shiftFlow.collectAsState(initial = null)
    val trips by remember(shift?.id) { repo.trips(shift?.id ?: 0L) }
        .collectAsState(initial = emptyList())
    var msg by remember { mutableStateOf("") }
    val s = shift

    if (s == null) {
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Нет открытой смены")
            Button(
                onClick = { scope.launch { onSelect(repo.newShift()) } },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Начать смену") }
            if (selectedId >= 0) {
                TextButton(onClick = { onSelect(-1L) }) { Text("К текущей смене") }
            }
        }
        return
    }

    var odo by remember(s.id, s.odometerStart) { mutableStateOf(s.odometerStart.toString()) }
    var dep by remember(s.id, s.departTime) { mutableStateOf(s.departTime) }
    var ret by remember(s.id, s.returnTime) { mutableStateOf(s.returnTime) }
    val odoInt = odo.trim().toIntOrNull()
    val dirty = (odoInt != null && odoInt != s.odometerStart) ||
        dep != s.departTime || ret != s.returnTime

    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Дата: ${fmtDate(s.date)}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).clickable {
                    val cal = Calendar.getInstance().apply { timeInMillis = s.date }
                    DatePickerDialog(ctx, { _, y, m, d ->
                        val nd = Calendar.getInstance().apply {
                            set(y, m, d, 12, 0, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        scope.launch {
                            repo.updateShift(s.copy(date = nd))
                            msg = "Дата изменена"
                        }
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            )
            Text(
                if (s.closed) "закрыта" else "открыта",
                color = if (s.closed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }

        EditField("Спидометр начальный, км", odo, Modifier.fillMaxWidth(), KeyboardType.Number) { odo = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditField("Выезд", dep, Modifier.weight(1f)) { dep = it }
            EditField("Возвращение", ret, Modifier.weight(1f)) { ret = it }
        }
        Button(
            onClick = {
                scope.launch {
                    repo.updateShift(
                        s.copy(
                            odometerStart = odoInt ?: s.odometerStart,
                            departTime = dep.trim(),
                            returnTime = ret.trim()
                        )
                    )
                    msg = "Смена сохранена"
                }
            },
            enabled = dirty,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Применить") }

        Text("Заявок: ${trips.size}, всего ${fmtKm(trips.sumOf { it.km })} км")

        trips.forEachIndexed { i, t ->
            TripCard(
                i + 1, t,
                onSave = { edited -> scope.launch { msg = repo.saveTrip(edited) } },
                onDelete = { scope.launch { repo.deleteTrip(t); msg = "Строка удалена" } },
                onRecalc = { scope.launch { msg = repo.recomputeTrip(t) } }
            )
        }

        Button(
            onClick = { scope.launch { repo.addBlankTrip(s.id); msg = "Добавлена пустая строка" } },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Добавить строку") }

        Button(
            onClick = { scope.launch { msg = repo.addReturnToBase(s.id) } },
            enabled = !s.closed,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Возврат на базу") }

        Button(
            onClick = {
                scope.launch {
                    val f = withContext(Dispatchers.IO) { repo.exportPdf(s, trips) }
                    msg = "Сохранено: ${f.absolutePath}"
                    openPdf(ctx, f)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Экспорт PDF") }

        if (!s.closed) {
            Button(
                onClick = {
                    onSelect(s.id)
                    scope.launch { repo.closeShift(s); msg = "Смена закрыта" }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Закрыть смену") }
        } else {
            Button(
                onClick = { scope.launch { repo.reopenShift(s); msg = "Смена открыта" } },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Открыть смену снова") }
        }

        if (selectedId >= 0) {
            TextButton(onClick = { onSelect(-1L) }, modifier = Modifier.fillMaxWidth()) {
                Text("К текущей смене")
            }
        }

        if (msg.isNotEmpty()) Text(msg)
    }
}

@Composable
fun TripCard(n: Int, t: TripEntity, onSave: (TripEntity) -> Unit, onDelete: () -> Unit, onRecalc: () -> Unit) {
    var draft by remember(t) { mutableStateOf(t) }
    var kmText by remember(t) { mutableStateOf(fmtKm(t.km)) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$n.", Modifier.padding(top = 12.dp))
                EditField("№ заявки", draft.orderNo, Modifier.weight(1f)) { draft = draft.copy(orderNo = it) }
                TextButton(onClick = onDelete) { Text("Удалить") }
            }
            EditField("Отправление", draft.fromText, Modifier.fillMaxWidth()) { draft = draft.copy(fromText = it) }
            EditField("Назначение", draft.toText, Modifier.fillMaxWidth()) { draft = draft.copy(toText = it) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditField("Км", kmText, Modifier.weight(1f), KeyboardType.Decimal) { kmText = it }
                TextButton(onClick = onRecalc) { Text("Пересчитать") }
            }
            if (draft.kmManual) {
                Text(
                    "Км не определены — введите вручную или нажмите «Пересчитать»",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = { onSave(draft.copy(km = parseNum(kmText) ?: draft.km)) }) {
                Text("Сохранить строку")
            }
        }
    }
}

@Composable
fun HistoryScreen(repo: Repo, onOpen: (Long) -> Unit) {
    val list by repo.shiftSummaries().collectAsState(initial = emptyList())
    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Смены", style = MaterialTheme.typography.titleLarge)
        if (list.isEmpty()) Text("Пока нет смен")
        list.forEach { s ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(s.shift.id) }) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fmtDate(s.shift.date),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (s.shift.closed) "закрыта" else "открыта",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (s.shift.closed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                    Text("Заявок: ${s.tripCount}, пробег: ${fmtKm(s.totalKm)} км")
                    Text(
                        "Спидометр: ${s.shift.odometerStart} → ${s.shift.odometerStart + s.totalKm.roundToInt()}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun TripsScreen(repo: Repo, onOpen: (Long) -> Unit) {
    val rows by repo.allTrips().collectAsState(initial = emptyList())
    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Все путевые: ${rows.size}", style = MaterialTheme.typography.titleLarge)
        if (rows.isEmpty()) Text("Пока нет заявок")
        var lastDay = -1L
        rows.forEach { r ->
            val d = dayStart(r.date)
            if (d != lastDay) {
                lastDay = d
                Text(
                    fmtDate(r.date),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Card(Modifier.fillMaxWidth().clickable { onOpen(r.trip.shiftId) }) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        (if (r.trip.orderNo.isBlank()) "Без номера" else "№ ${r.trip.orderNo}") +
                            " · ${fmtKm(r.trip.km)} км",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "${AddressNorm.short(r.trip.fromText)} → ${AddressNorm.short(r.trip.toText)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun StatsScreen(repo: Repo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kmRows by repo.kmRows().collectAsState(initial = emptyList())
    val fuelList by repo.fuel().collectAsState(initial = emptyList())
    var msg by remember { mutableStateOf("") }

    val now = System.currentTimeMillis()
    val d0 = dayStart(now)
    val w0 = weekStart(now)
    val m0 = monthStart(now)

    val kmDay = kmRows.filter { it.date >= d0 }.sumOf { it.km }
    val kmWeek = kmRows.filter { it.date >= w0 }.sumOf { it.km }
    val kmMonth = kmRows.filter { it.date >= m0 }.sumOf { it.km }

    val spentDay = fuelList.filter { it.date >= d0 }.sumOf { it.total }
    val spentWeek = fuelList.filter { it.date >= w0 }.sumOf { it.total }
    val spentMonth = fuelList.filter { it.date >= m0 }.sumOf { it.total }

    var liters by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var fuelDate by remember { mutableStateOf(System.currentTimeMillis()) }

    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Статистика", style = MaterialTheme.typography.titleLarge)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Пробег", style = MaterialTheme.typography.titleMedium)
                Text("Сегодня: ${fmtKm(kmDay)} км")
                Text("Неделя (с пн): ${fmtKm(kmWeek)} км")
                Text("Месяц: ${fmtKm(kmMonth)} км")
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Бензин", style = MaterialTheme.typography.titleMedium)
                Text("Сегодня: ${fmtMoney(spentDay)} ₽")
                Text("Неделя: ${fmtMoney(spentWeek)} ₽")
                Text("Месяц: ${fmtMoney(spentMonth)} ₽")
            }
        }

        Text("Новая заправка", style = MaterialTheme.typography.titleMedium)
        Button(
            onClick = {
                val cal = Calendar.getInstance().apply { timeInMillis = fuelDate }
                DatePickerDialog(ctx, { _, y, m, d ->
                    fuelDate = Calendar.getInstance().apply {
                        set(y, m, d, 12, 0, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Дата: ${fmtDate(fuelDate)}") }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditField("Литры", liters, Modifier.weight(1f), KeyboardType.Decimal) { liters = it }
            EditField("Цена за литр", price, Modifier.weight(1f), KeyboardType.Decimal) { price = it }
        }
        val l = parseNum(liters)
        val pr = parseNum(price)
        val total = if (l != null && pr != null) l * pr else 0.0
        Text("Сумма: ${fmtMoney(total)} ₽")

        Button(
            onClick = {
                val ll = l ?: 0.0
                val pp = pr ?: 0.0
                if (ll <= 0.0 || pp <= 0.0) {
                    msg = "Укажите литры и цену"
                } else {
                    scope.launch {
                        msg = repo.addFuel(fuelDate, ll, pp)
                        liters = ""
                        price = ""
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Добавить заправку") }

        if (msg.isNotEmpty()) Text(msg)

        Text("Заправки", style = MaterialTheme.typography.titleMedium)
        if (fuelList.isEmpty()) Text("Пока нет записей")
        fuelList.forEach { f ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${fmtDate(f.date)} · ${fmtNum(f.liters)} л × ${fmtMoney(f.pricePerLiter)} ₽",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("Итого: ${fmtMoney(f.total)} ₽", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        scope.launch {
                            repo.deleteFuel(f)
                            msg = "Запись удалена"
                        }
                    }) { Text("Удалить") }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var p by remember { mutableStateOf(Prefs.load(ctx)) }
    val update: (Prefs) -> Unit = { new ->
        p = new
        scope.launch(Dispatchers.IO) { Prefs.save(ctx, new) }
    }

    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Изменения сохраняются сразу", style = MaterialTheme.typography.bodySmall)
        EditField("Организация", p.org, Modifier.fillMaxWidth()) { update(p.copy(org = it)) }
        EditField("Марка автомобиля", p.car, Modifier.fillMaxWidth()) { update(p.copy(car = it)) }
        EditField("Госномер", p.plate, Modifier.fillMaxWidth()) { update(p.copy(plate = it)) }
        EditField("Водитель (ФИО полностью)", p.driver, Modifier.fillMaxWidth()) { update(p.copy(driver = it)) }
        EditField("Водитель (кратко)", p.driverShort, Modifier.fillMaxWidth()) { update(p.copy(driverShort = it)) }
        EditField("Горючее", p.fuel, Modifier.fillMaxWidth()) { update(p.copy(fuel = it)) }
        EditField("Проверил", p.checker, Modifier.fillMaxWidth()) { update(p.copy(checker = it)) }
        EditField("Адрес базы (откуда выезд)", p.baseAddress, Modifier.fillMaxWidth()) { update(p.copy(baseAddress = it)) }
        EditField("Город (для геокодера)", p.city, Modifier.fillMaxWidth()) { update(p.copy(city = it)) }

        Button(
            onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Включить службу доступности") }

        Button(
            onClick = {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Разрешить «поверх других окон»") }
    }
}

@Composable
fun EditField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier
    )
}

private fun openPdf(ctx: Context, file: File) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        ctx.startActivity(view)
    } catch (e: Exception) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Отправить PDF"))
    }
}
