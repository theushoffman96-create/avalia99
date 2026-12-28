package br.avalia99
import kotlin.math.hypot

// estimativa pela distância entre os centros dos bairros; não é rota
object Bairros {
    private val map = "aguarasa:579,456 altodepinheiros:550,712 anhanguera:433,790 aricanduva:578,511 arturalvim:540,484 barrafunda:525,667 belavista:561,646 belem:540,595 bomretiro:524,640 bras:545,616 brasilandia:470,690 butanta:572,708 cachoeirinha:465,665 cambuci:566,622 campobelo:626,669 campogrande:680,690 campolimpo:632,759 cangaiba:503,529 caporedondo:672,779 capaoredondo:672,779 carrao:551,538 casaverde:505,656 cidadeademar:669,655 cidadedutra:715,697 cidadelider:563,495 cidadetiradentes:594,400 consolacao:552,660 cursino:626,620 ermelinomatarazzo:509,481 freguesiadoo:500,697 grajau:775,697 guaianases:542,412 iguatemi:613,430 ipiranga:589,606 itaimbibi:585,678 itaimpaulista:501,398 itaquera:540,456 jabaquara:652,643 jacana:460,585 jaguara:508,755 jaguare:550,748 jaragua:455,740 jardimangela:712,769 jardimhelena:479,417 jardimpaulista:568,662 jardimsaoluis:683,737 josebonifacio:550,436 lajeado:535,400 lapa:522,705 liberdade:565,633 limao:506,674 mandaqui:482,635 marsilac:907,708 moema:601,662 mooca:560,597 morumbi:596,720 parelheiros:827,728 pari:534,617 parquedocarmo:575,470 pedreira:696,646 penha:529,542 perdizes:537,678 perus:405,753 pinheiros:567,702 pirituba:488,726 pontepequena:525,630 pontarasa:516,499 raposotavares:589,781 republica:543,643 riopequeno:565,755 sacoma:614,601 santacecilia:537,651 santana:500,625 santoamaro:652,704 saodomingos:496,742 saolucas:592,545 saomateus:600,478 saomiguel:498,444 saorafael:628,462 sapopemba:601,511 saude:618,635 se:550,634 socorro:680,706 tatuape:540,576 tremembe:455,620 tucuruvi:480,605 vilaandrade:631,734 vilacuruca:511,420 vilaformosa:566,544 vilaguilherme:512,605 vilajacui:500,460 vilaleopoldina:528,733 vilamaria:512,585 vilamariana:589,634 vilamatilde:541,523 vilamedeiros:490,578 vilaprudente:584,581 vilasonia:598,737 bomclima:452,520 campanario:670,605".split(' ').associate {
        val (n, p) = it.split(':'); val (a, b) = p.split(',')
        n to (23 + a.toInt() / 1000.0 to 46 + b.toInt() / 1000.0)
    }
    fun key(s: String): String? {
        val k = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it in 'a'..'z' }
        return listOf(k, k.drop(1)).firstOrNull { it in map } // o ícone pode virar uma letra
    }
    fun km(a: String, b: String): Double {
        val p = map.getValue(a); val q = map.getValue(b)
        return maxOf(4.0, 1.3 * hypot((p.first - q.first) * 111, (p.second - q.second) * 102))
    }
}
