package sk.ntnlabs.kyberia.data

/**
 * Koľko nodov vlákna si appka pri otvorení nodu pýta. Kyberia stránkuje odpovede podľa `listing_amount` (predvolene 32,
 * dá sa zmeniť v jej nastaveniach); pri zobrazení ho berie aj z POST-u – len pre tú stránku, nič sa neukladá.
 * Dvojnásobok webu: menej „Staršie odpovede na webe“, stále jedna požiadavka (stránka je len väčšia).
 */
object NodeListing {
    const val AMOUNT = 64

    /** Zobrazenie nodu ako na webe (bez `event`) s väčším zoznamom. Token session ako pri ostatných POST-och. */
    fun fields(anticsrf: String): List<Pair<String, String>> = listOf(
        "anticsrf" to anticsrf,
        "listing_amount" to AMOUNT.toString(),
    )
}
