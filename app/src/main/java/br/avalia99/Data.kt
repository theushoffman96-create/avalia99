package br.avalia99
import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity data class Offer(val value: Double, val km: Double, val minutes: Int, val rank: Int,
    val time: Long = System.currentTimeMillis(), @PrimaryKey(autoGenerate = true) val id: Long = 0) {
    val perKm get() = value / km
    val perHour get() = value / minutes * 60
    fun text() = "${LABELS[rank]}\nR$ %.2f • %.1f km • %d min\nR$ %.2f/km • R$ %.2f/h".format(BR, value, km, minutes, perKm, perHour)
}
val BR = java.util.Locale("pt", "BR")
val LABELS = listOf("NÃO VALE A PENA", "VALE MAIS OU MENOS", "VALE A PENA", "VALE MUITO A PENA")
val COLORS = listOf(0xFFC62828, 0xFFF9A825, 0xFF1565C0, 0xFF2E7D32)

@Dao interface OfferDao {
    @Insert suspend fun add(o: Offer)
    @Query("SELECT * FROM Offer ORDER BY time DESC") fun all(): Flow<List<Offer>>
}
@Database(entities = [Offer::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun offers(): OfferDao
    companion object {
        @Volatile private var i: Db? = null
        fun get(c: Context) = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "avalia.db").build().also { i = it }
        }
    }
}
