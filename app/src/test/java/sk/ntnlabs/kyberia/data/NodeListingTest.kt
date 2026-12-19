package sk.ntnlabs.kyberia.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.ntnlabs.kyberia.parse.NodeParser

class NodeListingTest {

    private val url = "https://kyberia.sk/id/5001/"
    private val html = requireNotNull(javaClass.getResourceAsStream("/fixtures/node.html")).use { it.readBytes().toString(Charsets.UTF_8) }
    private val page = NodeParser.parse(Jsoup.parse(html, url), 5001)

    @Test
    fun displayPostWithFixedListingAndOffset() {
        // Bez `event` je to na kyberii obyčajné zobrazenie – nič sa nemení ani neukladá.
        assertEquals(listOf("anticsrf" to "tok", "listing_amount" to "32"), NodeListing.fields("tok"))
        assertEquals(
            listOf("anticsrf" to "tok", "listing_amount" to "32", "get_children_offset" to "64"),
            NodeListing.fields("tok", offset = 64),
        )
    }

    @Test
    fun olderRepliesByDescendantsOrFullPage() {
        assertEquals(120, page.descendantsTotal)
        assertTrue(NodeListing.hasOlder(loaded = 32, lastPage = 32, descendants = 120))
        assertFalse(NodeListing.hasOlder(loaded = 120, lastPage = 24, descendants = 120))
        // Bez počtu na stránke: plná stránka = asi sú ďalšie.
        assertTrue(NodeListing.hasOlder(loaded = 32, lastPage = 32, descendants = null))
        assertFalse(NodeListing.hasOlder(loaded = 40, lastPage = 8, descendants = null))
    }

    @Test
    fun mergeKeepsHeaderAndDropsOverlap() {
        // Staršia stránka sa prekrýva o jednu odpoveď (medzitým pribudla nová) – tá sa nezopakuje.
        val ids = page.children.map { it.id }
        val older = page.copy(title = "iný", children = listOf(page.children.last(), page.children.first().copy(id = 4000)))
        val merged = NodeListing.merge(page, older)
        assertEquals(page.title, merged.title)
        assertEquals(ids + 4000L, merged.children.map { it.id })
    }
}
