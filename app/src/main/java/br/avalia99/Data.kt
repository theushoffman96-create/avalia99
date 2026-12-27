package br.avalia99
import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity data class Offer(val value: Double, val km: Double, val minutes: Int, val rank: Int,
    val time: Long = System.currentTimeMillis(), val accepted: Boolean = false, @ColumnInfo(defaultValue = "0") val partial: Boolean = false, @PrimaryKey(autoGenerate = true) val id: Long = 0) {
    val key get() = "$value|$km|$minutes"
    val net get() = value - km * Parser.COST
    val netText get() = "Líquido R$ %.2f".format(BR, net) + if (minutes > 0) " • R$ %.2f/h".format(BR, net / minutes * 60) else ""
    val perKm get() = value / km
    val perHour get() = if (minutes > 0) value / minutes * 60 else 0.0
    val hourText get() = if (minutes > 0) "R$ %.2f/h".format(BR, perHour) else "sem tempo"
    fun text() = "${LABELS[minOf(rank, 3)]}\nR$ %.2f • %.1f km%s\nR$ %.2f/km • %s".format(BR, value, km, if (minutes > 0) " • $minutes min" else "", perKm, hourText)
}
val BR = java.util.Locale("pt", "BR")
val LABELS = listOf("NÃO PEGUE", "DÁ PRA FAZER • LUCRO BAIXO", "PEGA ESSA! ★", "SEM A BUSCA • CONFIRA")
val COLORS = listOf(0xFFC62828, 0xFFB77900, 0xFF2E7D32, 0xFF5F6B7A)

@Dao interface OfferDao {
    @Query("UPDATE Offer SET accepted = :yes WHERE id = :id") suspend fun mark(id: Long, yes: Boolean)
    @Query("UPDATE Offer SET accepted = 1 WHERE id = (SELECT id FROM Offer WHERE value = :v AND km = :km AND minutes = :m ORDER BY time DESC LIMIT 1)")
    suspend fun accept(v: Double, km: Double, m: Int)
    @Insert suspend fun add(o: Offer)
    @Query("SELECT * FROM Offer ORDER BY time DESC") fun all(): Flow<List<Offer>>
}
@Database(entities = [Offer::class], version = 3, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun offers(): OfferDao
    companion object {
        @Volatile private var i: Db? = null
        fun get(c: Context) = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "avalia.db").addMigrations(object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) =
                    db.execSQL("ALTER TABLE Offer ADD COLUMN partial INTEGER NOT NULL DEFAULT 0")
            }).fallbackToDestructiveMigration().build().also { i = it }
        }
    }
}
