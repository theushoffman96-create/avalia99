package br.avalia99
import kotlin.math.roundToInt

object Parser {
    data class Line(val text: String, val top: Int, val height: Int)
    private val price = Regex("""^\s*R\$\s*(\d{1,4}(?:\.\d{3})*,\d{2})(?!\s*/)""")
    private val leg = Regex("""((?:\d+\s*h(?:\s*e)?\s*)?\d+\s*min|\d+\s*h(?:\s*e)?)\.?\s+(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
    private val hours = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE)
    private val mins = Regex("""(\d+)\s*min""", RegexOption.IGNORE_CASE)
    private val oneHour = Regex("""\b[lI](?=\s*h\b)""")
    // fim do cartão: botão, cancelamento ou cabeçalho do próximo
    private val end = Regex("""^\W*(escolher|cancelad|entrega\b)""", RegexOption.IGNORE_CASE)

    private fun num(s: String) = s.replace(',', '.').toDouble()
    // 2 = verde, 1 = amarelo, 0 = vermelho
    private fun rank(v: Double, great: Double, min: Double): Int {
        val r = cents(v)
        return if (r >= great) 2 else if (r >= min) 1 else 0
    }

    // ref = R$/km "perfeito"; o mínimo aceitável é 64% dele
    fun rankFor(perKm: Double, perHour: Double, ref: Double, useHour: Boolean): Int {
        val byKm = rank(perKm, cents(ref), cents(ref * 0.64))
        val k = ref / 2.5 // o R$/h sobe ou desce junto com a régua
        return if (useHour) minOf(byKm, rank(perHour, cents(55.0 * k), cents(32.0 * k))) else byKm
    }
    private fun cents(x: Double) = (x * 100).roundToInt() / 100.0

    // inDrive: "90 R$" e "2,6 km, 3 min"
    private val idPrice = Regex("""^\s*(\d{1,5}(?:,\d{2})?)\s*R\$\s*$""")
    private val idLeg = Regex("""^\W*(\d+(?:[.,]\d+)?)\s*(km|m)\b\s*[,.]?\s*((?:\d+\s*h\s*)?\d+\s*min|\d+\s*h)""", RegexOption.IGNORE_CASE)
    private val pickup = Regex("""pick.?up""", RegexOption.IGNORE_CASE)

    private fun inDrive(sorted: List<Line>): List<Offer> {
        var starts = sorted.indices.filter { idPrice.containsMatchIn(sorted[it].text) }
        // com o detalhe aberto, vale só a oferta dele (o fundo é ignorado)
        if (sorted.any { it.text.contains("Enviar minha oferta", true) }) starts = starts.takeLast(1)
        return starts.mapNotNull { i ->
            val value = num(idPrice.find(sorted[i].text)!!.groupValues[1])
            var mine = false
            val legs = mutableListOf<Pair<Int, Double>>()
            for (l in sorted.drop(i + 1)) {
                val t = l.text.replace(oneHour, "1")
                if (idPrice.containsMatchIn(t) || t.contains("Pedido criado", true)) break
                if (pickup.containsMatchIn(t)) mine = true
                // só depois de "Pick-up": os balões do mapa ficam de fora
                val m = if (mine) idLeg.find(t) else null
                if (m != null) {
                    val d = m.groupValues[3]
                    val min = (hours.find(d)?.groupValues?.get(1)?.toInt() ?: 0) * 60 + (mins.find(d)?.groupValues?.get(1)?.toInt() ?: 0)
                    legs += min to num(m.groupValues[1]) / if (m.groupValues[2].lowercase() == "m") 1000 else 1
                }
            }
            val min = legs.sumOf { it.first }
            val km = legs.sumOf { it.second }
            if (!mine || legs.size !in 1..2 || min <= 0 || km <= 0) null else {
                val rank = rankFor(value / km, value / min * 60, 2.5, true)
                Offer(value, km, min, rank, partial = legs.size == 1)
            }
        }
    }

    fun parse(lines: List<Line>): List<Offer> {
        if (lines.any { idPrice.containsMatchIn(it.text) }) return inDrive(lines.sortedBy { it.top })
        val out = mutableListOf<Offer>()
        var value: Double? = null
        var size = 0
        var cancelled = false
        val legs = mutableListOf<Pair<Int, Double>>()
        fun close() {
            val v = value
            if (v != null && !cancelled && legs.size == 2) {
                val min = legs.sumOf { it.first }
                val km = legs.sumOf { it.second }
                if (min > 0 && km > 0) out += Offer(v, km, min,
                    rankFor(v / km, v / min * 60, 2.5, true))
            }
            value = null; size = 0; cancelled = false; legs.clear()
        }
        for (l in lines.sortedBy { it.top }) {
            val t = l.text.replace(oneHour, "1")
            val p = price.find(t)
            if (p != null) {
                // o preço principal é o de fonte maior (ignora "Serviço extra")
                if (legs.isNotEmpty()) close()
                if (l.height > size) { value = num(p.groupValues[1].replace(".", "")); size = l.height }
                continue
            }
            if (end.containsMatchIn(t)) { cancelled = t.contains("cancelad", true); close(); continue }
            leg.find(t)?.let { m ->
                val d = m.groupValues[1]
                val min = (hours.find(d)?.groupValues?.get(1)?.toInt() ?: 0) * 60 + (mins.find(d)?.groupValues?.get(1)?.toInt() ?: 0)
                val km = num(m.groupValues[2]) / if (m.groupValues[3].lowercase() == "m") 1000 else 1
                legs += min to km
            }
        }
        close()
        return out
    }
}
