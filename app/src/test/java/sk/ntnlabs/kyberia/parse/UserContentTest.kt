package sk.ntnlabs.kyberia.parse

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Príspevok či správa nesmie appke podstrčiť ovládanie stránky (conf, SELF, logout, formulár). */
class UserContentTest {

    private val url = "https://kyberia.sk/id/5001/"
    private val html = requireNotNull(javaClass.getResourceAsStream("/fixtures/node.html")).use { it.readBytes().toString(Charsets.UTF_8) }

    /** Do témy nodu a do tela prvej odpovede vloží [planted] (ako by to napísal hocikto v diskusii). */
    private fun withPlanted(planted: String, source: String = html) = Jsoup.parse(
        source
            .replace("Koniec.", "Koniec. $planted")
            .replace("Pozrite si toto video:<br>", "Pozrite si toto video:<br>$planted"),
        url,
    )

    @Test
    fun confLinkInPostsDoesNotMakeNodeEditable() {
        val page = NodeParser.parse(withPlanted("<a href='/id/5001/666'>conf</a>"), 5001)
        assertNull(page.confTemplate)
        assertEquals(listOf(null, null, null), page.children.map { it.confTemplate })
    }

    @Test
    fun selfLinkInPostsOrListsIsNotOwnId() {
        val planted = "<a name='SELF :: own profile' title='SELF :: own profile' href='/id/666'>self</a>"
        assertNull(UserInfoParser.parse(withPlanted(planted)).userId)
        // Priateľ v node, ktorý sa volá „SELF …“: title odkazu je cudzí názov nodu.
        val friends = Jsoup.parse("<div class='active_friend'><a href='/id/7000' title='SELF :: x'>[x]</a></div>", url)
        assertNull(UserInfoParser.parse(friends).userId)
        // Skutočný SELF v hlavičke ostáva.
        val real = Jsoup.parse("[ <a name='SELF :: own profile' href='/id/777'>self</a> ] $planted", url)
        assertEquals(777L, UserInfoParser.parse(real).userId)
    }

    @Test
    fun logoutButtonInPostIsNotLoggedIn() {
        val planted = "<form method='post'><input type='submit' name='event' value='logout'></form>"
        val login = requireNotNull(javaClass.getResourceAsStream("/fixtures/login.html")).use { it.readBytes().toString(Charsets.UTF_8) }
        val page = Jsoup.parse(login.replace("</body>", "<div id='topic'>$planted</div></body>"), url)
        assertFalse(Session.isLoggedIn(page))
        assertEquals(PageKind.LOGGED_OUT, Session.classify(page))
        assertTrue(Session.isLoggedIn(Fixtures.load("bookmarks.html", "https://kyberia.sk/id/19/")))
    }

    @Test
    fun formInTopicIsNotTheKForm() {
        val realK = Regex("""<form action="/id/5001/" method="post">.*?</form>""", RegexOption.DOT_MATCHES_ALL)
        val withoutRealK = html.replace(realK, "")
        val planted = "<form action='/id/6666/' method='post'><input type='hidden' name='anticsrf' value='x'>" +
            "<button type='submit' name='event' value='K'>K</button></form>"
        assertNotNull(NodeActionsParser.kNode(Fixtures.load("node.html", url)))
        assertNull(NodeActionsParser.kNode(Jsoup.parse(withoutRealK.replace("Koniec.", "Koniec. $planted"), url)))
    }
}
