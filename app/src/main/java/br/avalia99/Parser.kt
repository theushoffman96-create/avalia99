package br.avalia99
import kotlin.math.abs
import kotlin.math.roundToInt

object Parser {
    data class Line(val text: String, val top: Int, val height: Int, val left: Int = 0)
    private val price = Regex("""^[^$]{0,6}?R\s?[S$]\s*(\d{1,4}(?:\.\d{3})*[,.]\d{2})(?!\d)(?!\s*/)""")
    private val leg = Regex("""((?:\d+\s*h(?:\s*e)?\s*)?\d+\s*min|\d+\s*h(?:\s*e)?)\.?[\s(]+(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
    private val hours = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE)
    private val mins = Regex("""(\d+)\s*min""", RegexOption.IGNORE_CASE)
    private val oneHour = Regex("""\b[lI](?=\s*h\b)""")
    // fim do cartão: botão, cancelamento ou cabeçalho do próximo
    private val end = Regex("""^\W*(escolher|cancelad|entrega\b)""", RegexOption.IGNORE_CASE)

    // o "(" em negrito da 99 pode ser lido como dígito: "(10 min" vira "610 min".
    // A 99 escreve "1 h e 14 min", então minutos acima de 59 são leitura errada.
    fun legMinutes(d: String): Int {
        var h = hours.find(d)?.groupValues?.get(1)?.toInt() ?: 0
        var m = mins.find(d)?.groupValues?.get(1)?.toInt() ?: 0
        if (h >= 10) h %= 10
        if (m >= 60) m = if (m % 100 < 60) m % 100 else m % 10
        return h * 60 + m
    }
    private fun num(s: String) = s.replace(',', '.').toDouble()
    const val COST = 0.98 // custo do carro por km
    // 2 = verde, 1 = amarelo, 0 = vermelho. ref = R$/km mínimo; "muito boa" = 1,4 x ref
    fun rankFor(perKm: Double, perHour: Double, ref: Double, useHour: Boolean): Int {
        val km = cents(perKm)
        if (km < cents(ref) || km <= COST) return 0
        val great = km >= cents(ref * 1.4)
        if (!useHour) return if (great) 2 else 1
        if (perHour <= 0) return 1 // sem tempo na tela: nunca verde
        val netHour = cents(perHour * (1 - COST / perKm))
        val f = minOf(1.0, ref / 2.0) // abaixar o mínimo por km afrouxa o R$/h na mesma proporção
        if (netHour < cents(35 * f)) return 0
        return if (great && cents(perHour) > cents(60 * f) && netHour >= cents(50 * f)) 2 else 1
    }
    private fun cents(x: Double) = (x * 100).roundToInt() / 100.0

    // inDrive: lista ("R$ 28" + "~3,9 km ~5,7 km") e detalhe ("Aceitar por R$ 28")
    private val idScreen = Regex("""Pedidos de viagem|Aceitar por|~\s*\d+([.,]\d+)?\s*km|R\$\s*[\d,]+\s*/\s*km""", RegexOption.IGNORE_CASE)
    private val idPrice = Regex("""^\s*R\$\s*(\d{1,5}(?:,\d{2})?)\s*$""")
    private val idAccept = Regex("""Aceitar por\s*R\$\s*(\d{1,5}(?:,\d{2})?)""", RegexOption.IGNORE_CASE)
    private val idPaid = Regex("""^\s*R\$\s*\d+(,\d{2})?\s*,""")
    private val idKm = Regex("""(\d+(?:[.,]\d+)?)\s*km\b""", RegexOption.IGNORE_CASE)
    private val onlyMin = Regex("""^\s*(\d+)\s*min\.?\s*$""", RegexOption.IGNORE_CASE)
    private val onlyKm = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*km\s*$""", RegexOption.IGNORE_CASE)

    // inDrive fretes: "130 R$" e "12,3 km, 16 min"
    // ofertas da 99 marcadas com cartão
    val cardPayments = HashSet<String>()
    private val zero = Regex("""(?<=\d)[Oo](?=[\d,.]|\s*(?:km|min))""")
    private val cardText = Regex("""cart.o|maquininha""", RegexOption.IGNORE_CASE)

    var detailOpen = false
        private set
    private val rsAfter = Regex("""^\s*(\d{1,5}(?:,\d{2})?)\s*R\$\s*$""")
    private val kmMin = Regex("""^\W*(\d+(?:[.,]\d+)?)\s*(km|m)\b\s*[,.]?\s*((?:\d+\s*h\s*)?\d+\s*min|\d+\s*h)""", RegexOption.IGNORE_CASE)
    private val pickupCar = Regex("""pick.?up""", RegexOption.IGNORE_CASE)

    private fun freight(sorted: List<Line>): List<Offer> {
        var starts = sorted.indices.filter { rsAfter.containsMatchIn(sorted[it].text) }
        detailOpen = sorted.any { it.text.contains("Enviar minha oferta", true) }
        if (detailOpen) starts = starts.takeLast(1) // o fundo é ignorado
        return starts.mapNotNull { i ->
            val value = num(rsAfter.find(sorted[i].text)!!.groupValues[1])
            var mine = false // só Pick-up: Van e outros ficam de fora
            val legs = mutableListOf<Pair<Int, Double>>()
            for (l in sorted.drop(i + 1)) {
                val t = l.text.replace(oneHour, "1")
                if (rsAfter.containsMatchIn(t) || t.contains("Pedido criado", true)) break
                if (pickupCar.containsMatchIn(t)) mine = true
                val m = (if (mine) kmMin.find(t) else null) ?: continue
                val d = m.groupValues[3]
                val min = (hours.find(d)?.groupValues?.get(1)?.toInt() ?: 0) * 60 + (mins.find(d)?.groupValues?.get(1)?.toInt() ?: 0)
                legs += min to num(m.groupValues[1]) / if (m.groupValues[2].lowercase() == "m") 1000 else 1
            }
            val km = legs.sumOf { it.second }
            if (!mine || legs.size !in 1..2 || km <= 0) null
            else offer(value, km, legs.sumOf { it.first }).copy(partial = legs.size == 1)
        }
    }

    private class Seen(val address: String, val offer: Offer, val at: Long)
    private val memory = mutableListOf<Seen>()
    private fun clean(a: String) = a.substringBefore('(').lowercase().filter { it.isLetterOrDigit() }
    private fun remember(address: String, o: Offer) {
        val a = clean(address)
        if (a.length < 6) return
        memory.removeAll { it.address == a && it.offer.value == o.value }
        memory += Seen(a, o, System.currentTimeMillis())
        if (memory.size > 20) memory.removeAt(0)
    }
    // sem horário na tela, o R$/h não entra
    private fun offer(value: Double, km: Double, min: Int) =
        Offer(value, km, min, rankFor(value / km, if (min > 0) value / min * 60 else 0.0, 2.0, true))

    private fun inDrive(sorted: List<Line>): List<Offer> {
        val accept = sorted.firstNotNullOfOrNull { idAccept.find(it.text) }
        if (accept != null) return detail(sorted, num(accept.groupValues[1]))
        val starts = sorted.indices.filter { idPrice.containsMatchIn(sorted[it].text) }
        return starts.mapNotNull { i ->
            val value = num(idPrice.find(sorted[i].text)!!.groupValues[1])
            val next = starts.firstOrNull { it > i } ?: sorted.size
            val part = sorted.subList(i + 1, next)
            val kms = mutableListOf<Double>()
            var address = ""
            for (l in part) {
                if ('$' in l.text) break
                val found = idKm.findAll(l.text).map { num(it.groupValues[1]) }.toList()
                if (found.isEmpty() && kms.size == 2) { address = l.text; break }
                kms += found
            }
            // busca + viagem; com uma só, nada é presumido
            if (kms.size != 2 || kms.sum() <= 0) null
            else offer(value, kms.sum(), 0).also { remember(address, it) }
        }
    }

    private fun detail(sorted: List<Line>, value: Double): List<Offer> {
        // balões do mapa: "10 min." com "4,0 km" logo abaixo
        val legs = sorted.mapNotNull { t ->
            val min = onlyMin.find(t.text)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            val km = sorted.firstOrNull {
                it.top > t.top && it.top - t.top < t.height * 3 && abs(it.left - t.left) < t.height * 3 && onlyKm.containsMatchIn(it.text)
            } ?: return@mapNotNull null
            min to num(onlyKm.find(km.text)!!.groupValues[1])
        }
        val paid = sorted.indexOfFirst { idPaid.containsMatchIn(it.text) }
        if (legs.size == 2) {
            val o = offer(value, legs.sumOf { it.second }, legs.sumOf { it.first })
            if (paid >= 2) remember(sorted[paid - 2].text, o)
            return listOf(o)
        }
        // balões cobertos ou fora da tela: usa a mesma oferta lida há pouco
        val now = System.currentTimeMillis()
        val known = memory.lastOrNull { s ->
            now - s.at < 180_000 && s.offer.value == value && sorted.any { clean(it.text).startsWith(s.address) }
        }
        return listOfNotNull(known?.offer)
    }

    // Lalamove: só a tela do pedido tem coleta ("~X km de você") e entrega
    val noTime = HashSet<String>() // ofertas sem tempo: julgadas só por R$/km
    var lalamove = false
        private set
    private val llDetail = Regex("""endere.o completo|reportar pedido|parece suspeito|aceitar o pedido|seja o primeiro a come""", RegexOption.IGNORE_CASE)
    private val llList = Regex("""colete agora|acima de 50""", RegexOption.IGNORE_CASE)
    private val llPickup = Regex("""(\d+(?:[.,]\d+)?)\s*km\s*de\s*voc""", RegexOption.IGNORE_CASE)
    private val llTrip = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(km|m)\s*$""", RegexOption.IGNORE_CASE)
    private val llPrice = Regex("""^[^$]{0,8}?R\s?[S$]\s*(\d{1,3}(?:\.\d{3})*,\d{2})(?:\s*\+\s*(?:R\$\s*)?(\d{1,3}(?:\.\d{3})*,\d{2}))?""")
    private var llPick: Double? = null
    private var llKm: Double? = null
    private var llOffer: Offer? = null
    private var llAt = 0L

    private fun llReset() { llPick = null; llKm = null; llOffer = null }
    private fun money(s: String) = s.replace(".", "").replace(',', '.').toDouble()

    private fun lalaDetail(sorted: List<Line>): List<Offer> {
        val now = System.currentTimeMillis()
        if (now - llAt > 180_000) llReset()
        llAt = now
        val pick = sorted.firstNotNullOfOrNull { llPickup.find(it.text) }?.let { num(it.groupValues[1]) }
        val trip = sorted.firstNotNullOfOrNull { llTrip.find(it.text) }?.let {
            num(it.groupValues[1]) / if (it.groupValues[2].lowercase() == "m") 1000 else 1
        }
        if (trip != null) {
            // outro pedido: descarta o que foi lido antes
            if (trip != llKm || (pick != null && pick != llPick)) { llReset(); llKm = trip }
            if (pick != null) llPick = pick
        }
        val km = llKm ?: return emptyList()
        // "+ 3,00" é somado ao preço
        sorted.firstNotNullOfOrNull { llPrice.find(it.text) }?.let { m ->
            val value = money(m.groupValues[1]) + if (m.groupValues[2].isEmpty()) 0.0 else money(m.groupValues[2])
            val total = km + (llPick ?: 0.0)
            if (total > 0) llOffer = Offer(value, total, 0, rankFor(value / total, 0.0, 2.0, false), partial = llPick == null)
                .also { noTime += it.key }
        }
        return listOfNotNull(llOffer)
    }

    // lista da Lalamove: um selo por pedido, na altura do preço
    data class Badge(val value: Double, val pickup: Double?, val trip: Double?, val y: Int)
    @Volatile var badges = emptyList<Badge>()
    private val llHead = Regex("""(\d+(?:[.,]\d+)?)\s*km\W*colete""", RegexOption.IGNORE_CASE)
    private val llLater = Regex("""^\W*(hoje|amanh|\d{1,2} de )""", RegexOption.IGNORE_CASE)

    private fun lalaList(sorted: List<Line>): List<Badge> {
        val out = mutableListOf<Badge>()
        var open = false
        var pick: Double? = null
        val places = mutableListOf<String>()
        for (l in sorted) {
            val head = llHead.find(l.text)
            if (head != null || llLater.containsMatchIn(l.text)) {
                open = true; pick = head?.let { num(it.groupValues[1]) }; places.clear(); continue
            }
            if (!open) continue
            val price = llPrice.find(l.text)
            if (price == null) { Bairros.key(l.text)?.let { places += it }; continue }
            val value = money(price.groupValues[1]) + if (price.groupValues[2].isEmpty()) 0.0 else money(price.groupValues[2])
            val trip = if (places.size == 2) Bairros.km(places[0], places[1]) else null
            out += Badge(value, pick, trip, l.top + l.height / 2)
            open = false
        }
        return out
    }

    // endereço de entrega de cada oferta da 99, para o raio
    val dest = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun destKey(value: Double, km: Double) = "${cents(value)}|${(km * 10).roundToInt()}"
    private val adLeg = Regex("""min\s+(\d+(?:[.,]\d+)?)\s*(km|m)\b\)?""", RegexOption.IGNORE_CASE)
    private fun readDest(sorted: List<Line>) {
        var value: Double? = null
        var km = 0.0
        var address = ""
        var open = false
        for (l in sorted) {
            val p = price.find(l.text)
            val leg = adLeg.find(l.text)
            if (p != null) { value = p.groupValues[1].replace(".", "").replace(',', '.').toDoubleOrNull(); km = 0.0; address = ""; open = false }
            else if (leg != null) {
                km += num(leg.groupValues[1]) / if (leg.groupValues[2].lowercase() == "m") 1000 else 1
                address = l.text.substring(leg.range.last + 1).trim(); open = true
            } else if (open && !end.containsMatchIn(l.text) && !l.text.contains("parada")) address += " " + l.text
            else open = false
            value?.let { if (address.isNotBlank()) dest[destKey(it, km)] = address.trim() }
        }
    }

    var priceTop = -1

    fun parse(lines: List<Line>): List<Offer> {
        priceTop = -1
        badges = emptyList()
        detailOpen = false
        lalamove = false
        if (lines.any { llDetail.containsMatchIn(it.text) }) { lalamove = true; return lalaDetail(lines.sortedBy { it.top }) }
        // lista da Lalamove: sem a distância da entrega, não avalia
        if (lines.any { llList.containsMatchIn(it.text) }) { llReset(); badges = lalaList(lines.sortedBy { it.top }); return emptyList() }
        readDest(lines.sortedBy { it.top })
        if (lines.any { rsAfter.containsMatchIn(it.text) }) return freight(lines.sortedBy { it.top })
        if (lines.any { idScreen.containsMatchIn(it.text) }) return inDrive(lines.sortedBy { it.top })
        val out = mutableListOf<Offer>()
        var value: Double? = null
        var size = 0
        var top = -1
        var cancelled = false
        var card = false
        val legs = mutableListOf<Pair<Int, Double>>()
        fun close() {
            val v = value
            if (v != null && !cancelled && legs.size == 2) {
                val min = legs.sumOf { it.first }
                val km = legs.sumOf { it.second }
                if (min > 0 && km > 0 && out.isEmpty()) priceTop = top
                if (min > 0 && km > 0) out += Offer(v, km, min,
                    rankFor(v / km, v / min * 60, 2.0, true)).also { o -> if (card) cardPayments += o.key else cardPayments -= o.key }
            }
            value = null; size = 0; cancelled = false; card = false; legs.clear()
        }
        for (l in lines.sortedBy { it.top }) {
            val t = l.text.replace(oneHour, "1").replace(zero, "0")
            val p = price.find(t)
            if (p != null) {
                // o preço principal é o de fonte maior (ignora "Serviço extra")
                if (legs.isNotEmpty()) close()
                if (l.height > size) { value = p.groupValues[1].filter { it.isDigit() }.toLong() / 100.0; size = l.height; top = l.top }
                continue
            }
            if (value != null && cardText.containsMatchIn(t)) card = true
            if (end.containsMatchIn(t)) { cancelled = t.contains("cancelad", true); close(); continue }
            leg.find(t)?.let { m ->
                val d = m.groupValues[1]
                val min = legMinutes(d)
                val km = num(m.groupValues[2]) / if (m.groupValues[3].lowercase() == "m") 1000 else 1
                legs += min to km
            }
        }
        close()
        return out
    }
}
