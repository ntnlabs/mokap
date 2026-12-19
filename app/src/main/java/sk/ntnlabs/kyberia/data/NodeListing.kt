package sk.ntnlabs.kyberia.data

import sk.ntnlabs.kyberia.parse.NodePage

/**
 * Stránkovanie odpovedí v node. Kyberia dá na stránku [AMOUNT] odpovedí **vrátane vnorených**, zoradených od
 * najnovšieho vlákna aj s celým podstromom – pri živej debate je na prvej stránke len pár priamych odpovedí.
 * Ďalšiu stránku dá zobrazenie nodu s `get_children_offset` (ako šípky na webe; POST bez `event` je obyčajné
 * zobrazenie, nič sa nemení ani neukladá). Appka ju stiahne len na ťuknutie – jedna požiadavka na stránku.
 */
object NodeListing {
    const val AMOUNT = 32

    /**
     * Zobrazenie nodu od [offset] (počet odpovedí vlákna, ktoré už appka má). `listing_amount` napevno, aby stránky
     * na seba sadli bez ohľadu na nastavenie používateľa na kyberii. Token session ako pri ostatných POST-och.
     */
    fun fields(anticsrf: String, offset: Int = 0): List<Pair<String, String>> = buildList {
        add("anticsrf" to anticsrf)
        add("listing_amount" to AMOUNT.toString())
        if (offset > 0) add("get_children_offset" to offset.toString())
    }

    /**
     * Sú staršie odpovede? Podľa počtu všetkých odpovedí vo vlákne ([descendants]), keď ho stránka ukazuje; inak
     * podľa toho, či bola posledná stránka plná.
     */
    fun hasOlder(loaded: Int, lastPage: Int, descendants: Int?): Boolean =
        if (descendants != null) loaded < descendants else lastPage >= AMOUNT

    /**
     * Staršia stránka pod doterajšie odpovede, bez duplicít – keď medzitým pribudne odpoveď, kyberia posunie poradie
     * a stránky sa prekryjú. Hlavička nodu (téma, formuláre, K) ostáva z prvej stránky.
     */
    fun merge(page: NodePage, older: NodePage): NodePage {
        val known = page.children.mapTo(HashSet()) { it.id }
        return page.copy(children = page.children + older.children.filter { it.id !in known })
    }
}
