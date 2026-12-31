package br.avalia99

import android.content.Context
import android.location.Geocoder
import android.location.Location
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// distância em LINHA RETA da entrega até a casa
object Radius {
    private val io = Executors.newSingleThreadExecutor()
    private val cache = ConcurrentHashMap<String, Float>() // -1 = não localizado
    private fun prefs(c: Context) = c.getSharedPreferences("s", Context.MODE_PRIVATE)
    fun on(c: Context) = prefs(c).getBoolean("radiusOn", false)
    fun km(c: Context) = prefs(c).getInt("radius", 15)

    @Suppress("DEPRECATION")
    private fun find(c: Context, address: String) = try {
        Geocoder(c, BR).getFromLocationName(address, 1)?.firstOrNull()
    } catch (e: Exception) { null }

    fun saveHome(c: Context, address: String, done: (String) -> Unit) = io.execute {
        val a = find(c, address)
        if (a != null) {
            prefs(c).edit().putString("home", address).putFloat("homeLat", a.latitude.toFloat())
                .putFloat("homeLon", a.longitude.toFloat()).apply()
            cache.clear()
        }
        val msg = a?.getAddressLine(0)?.let { "Casa: $it" } ?: "Endereço não encontrado"
        android.os.Handler(android.os.Looper.getMainLooper()).post { done(msg) }
    }

    private fun address(o: Offer) = Parser.dest[Parser.destKey(o.value, o.km)]
    private fun distance(o: Offer) = address(o)?.let { cache[it] }
    fun pending(c: Context, o: Offer) = on(c) && address(o) != null && distance(o) == null

    fun label(c: Context, o: Offer): String {
        if (!on(c)) return ""
        val d = distance(o)
        return when {
            !prefs(c).contains("homeLat") -> "Raio: cadastre sua casa"
            d == null && address(o) != null -> "Conferindo o raio..."
            d == null || d < 0 -> "⚠ Raio não conferido"
            d > km(c) -> "FORA DO RAIO: %.0f km de casa".format(d)
            else -> "Dentro do raio: %.0f km de casa".format(d)
        }
    }

    fun rate(c: Context, o: Offer, ready: () -> Unit): Offer {
        val p = prefs(c)
        if (!on(c) || !p.contains("homeLat")) return o
        val address = address(o) ?: return o
        val d = cache[address]
        if (d == null) {
            cache[address] = -1f
            io.execute {
                val parts = address.split(',').take(2).joinToString(",")
                val a = find(c, "$parts, SP, Brasil")
                if (a != null) {
                    val r = FloatArray(1)
                    Location.distanceBetween(p.getFloat("homeLat", 0f).toDouble(), p.getFloat("homeLon", 0f).toDouble(), a.latitude, a.longitude, r)
                    cache[address] = r[0] / 1000
                }
                ready()
            }
            return o
        }
        return if (d > km(c)) o.copy(rank = 0) else o
    }
}
