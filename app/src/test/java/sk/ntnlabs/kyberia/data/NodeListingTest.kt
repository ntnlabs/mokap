package sk.ntnlabs.kyberia.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NodeListingTest {

    @Test
    fun displayPostAsksForDoubleListingWithoutEvent() {
        // Bez `event` je to na kyberii obyčajné zobrazenie – nič sa nemení ani neukladá.
        assertEquals(listOf("anticsrf" to "tok", "listing_amount" to "64"), NodeListing.fields("tok"))
        assertEquals(64, NodeListing.AMOUNT)
    }
}
