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
    private fun rank(v: Double, a: Double, b: Double, c: Double): Int {
        val r = (v * 100).roundToInt() / 100.0
        return if (r >= a) 3 else if (r >= b) 2 else if (r >= c) 1 else 0
    }

    fun parse(lines: List<Line>): List<Offer> {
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
                    minOf(rank(v / km, 2.5, 2.0, 1.6), rank(v / min * 60, 55.0, 42.0, 32.0)))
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
