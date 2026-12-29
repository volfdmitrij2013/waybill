package ru.waybill

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "addresses", indices = [Index(value = ["normKey"], unique = true)])
data class AddressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val raw: String,
    val normKey: String,
    val lat: Double? = null,
    val lon: Double? = null
)

@Entity(tableName = "distances", primaryKeys = ["fromId", "toId"])
data class DistanceEntity(
    val fromId: Long,
    val toId: Long,
    val km: Double,
    val source: String,
    val updatedAt: Long
)

@Entity(tableName = "shifts")
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long,
    val odometerStart: Int = 0,
    val departTime: String = "08:00",
    val returnTime: String = "17:00",
    val closed: Boolean = false
)

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shiftId: Long,
    val orderNo: String,
    val fromText: String,
    val toText: String,
    val fromId: Long,
    val toId: Long,
    val km: Double,
    val kmManual: Boolean = false,
    val position: Int
)

@Entity(tableName = "fuel")
data class FuelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long,
    val liters: Double,
    val pricePerLiter: Double,
    val total: Double,
    val odometer: Int = 0
)

data class ShiftSummary(
    @Embedded val shift: ShiftEntity,
    val totalKm: Double,
    val tripCount: Int
)

data class TripWithDate(
    @Embedded val trip: TripEntity,
    val date: Long
)

data class KmRow(val date: Long, val km: Double)

@Dao
interface WaybillDao {
    @Query("SELECT * FROM addresses WHERE normKey = :k LIMIT 1")
    suspend fun findAddress(k: String): AddressEntity?

    @Query("SELECT * FROM addresses WHERE id = :id")
    suspend fun address(id: Long): AddressEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAddress(a: AddressEntity): Long

    @Query("UPDATE addresses SET lat = :lat, lon = :lon WHERE id = :id")
    suspend fun setCoords(id: Long, lat: Double, lon: Double)

    @Query("SELECT * FROM distances WHERE fromId = :f AND toId = :t LIMIT 1")
    suspend fun findDistance(f: Long, t: Long): DistanceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDistance(d: DistanceEntity)

    @Query("DELETE FROM distances WHERE (fromId = :a AND toId = :b) OR (fromId = :b AND toId = :a)")
    suspend fun deleteDistanceBoth(a: Long, b: Long)

    @Query("SELECT * FROM shifts WHERE closed = 0 ORDER BY date DESC LIMIT 1")
    fun openShift(): Flow<ShiftEntity?>

    @Query("SELECT * FROM shifts WHERE closed = 0 ORDER BY date DESC LIMIT 1")
    suspend fun openShiftNow(): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE id = :id")
    fun shift(id: Long): Flow<ShiftEntity?>

    @Query("SELECT * FROM shifts WHERE id = :id")
    suspend fun shiftNow(id: Long): ShiftEntity?

    @Query("SELECT s.*, (SELECT IFNULL(SUM(t.km), 0) FROM trips t WHERE t.shiftId = s.id) AS totalKm, (SELECT COUNT(*) FROM trips t WHERE t.shiftId = s.id) AS tripCount FROM shifts s ORDER BY s.date DESC")
    fun shiftSummaries(): Flow<List<ShiftSummary>>

    @Insert suspend fun insertShift(s: ShiftEntity): Long
    @Update suspend fun updateShift(s: ShiftEntity)

    @Query("SELECT * FROM trips WHERE shiftId = :shiftId ORDER BY position, id")
    fun trips(shiftId: Long): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE shiftId = :shiftId ORDER BY position, id")
    suspend fun tripsNow(shiftId: Long): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun trip(id: Long): TripEntity?

    @Query("SELECT t.*, s.date AS date FROM trips t JOIN shifts s ON s.id = t.shiftId ORDER BY s.date DESC, t.position ASC, t.id ASC")
    fun allTrips(): Flow<List<TripWithDate>>

    @Query("SELECT s.date AS date, t.km AS km FROM trips t JOIN shifts s ON s.id = t.shiftId")
    fun kmRows(): Flow<List<KmRow>>

    @Insert suspend fun insertTrip(t: TripEntity): Long
    @Update suspend fun updateTrip(t: TripEntity)
    @Delete suspend fun deleteTrip(t: TripEntity)

    @Query("SELECT * FROM fuel ORDER BY date DESC, id DESC")
    fun fuel(): Flow<List<FuelEntity>>

    @Insert suspend fun insertFuel(f: FuelEntity): Long
    @Delete suspend fun deleteFuel(f: FuelEntity)
}

@Database(
    entities = [AddressEntity::class, DistanceEntity::class, ShiftEntity::class, TripEntity::class, FuelEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): WaybillDao

    companion object {
        @Volatile private var inst: AppDb? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `fuel` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`date` INTEGER NOT NULL, " +
                        "`liters` REAL NOT NULL, " +
                        "`pricePerLiter` REAL NOT NULL, " +
                        "`total` REAL NOT NULL, " +
                        "`odometer` INTEGER NOT NULL)"
                )
            }
        }

        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "waybill.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { inst = it }
        }
    }
}
