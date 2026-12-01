package sk.ntnlabs.kyberia.parse

import java.nio.charset.Charset
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.FormElement

/**
 * Generické čítanie formulárov. Kyberia posiela akcie ako `event=<názov>` spolu
 * so skrytým `anticsrf` tokenom, takže stačí odoslať to, čo by odoslal prehliadač.
 */
object Forms {

    /** Polia, ktoré by prehliadač odoslal – bez tlačidiel, súborov a hesiel. */
    fun fields(form: FormElement): List<Pair<String, String>> = form.elements().mapNotNull { el ->
        val name = el.attr("name")
        if (name.isEmpty() || el.hasAttr("disabled")) return@mapNotNull null
        when (el.normalName()) {
            "input" -> when (el.attr("type").lowercase()) {
                "password", "file", "submit", "button", "image", "reset" -> null
                "checkbox", "radio" ->
                    if (el.hasAttr("checked")) name to el.attr("value").ifEmpty { "on" } else null
                else -> name to el.attr("value")
            }
            "textarea" -> name to el.`val`()
            "select" -> {
                val option = el.selectFirst("option[selected]") ?: el.selectFirst("option")
                option?.let { name to (if (it.hasAttr("value")) it.attr("value") else it.text()) }
            }
            else -> null
        }
    }

    /** Pomenované submit tlačidlo; s [event] len to, ktoré má danú hodnotu. */
    fun submitButton(form: FormElement, event: String? = null): Pair<String, String>? =
        form.elements()
            .firstOrNull { it.isSubmit() && it.attr("name").isNotEmpty() && (event == null || it.attr("value") == event) }
            ?.let { it.attr("name") to it.attr("value") }

    /** Token session – na stránke je jeden pre všetky formuláre (napr. v tlačidle logout). */
    fun anticsrf(document: Document): String? =
        document.select("input[name=anticsrf]").firstNotNullOfOrNull { it.attr("value").ifEmpty { null } }

    /** Formulár stránky – nie formulár vložený do príspevku či správy ([UserContent]). */
    fun find(document: Document, predicate: (FormElement) -> Boolean): FormElement? =
        document.select("form").filterIsInstance<FormElement>().filterNot(UserContent::written).firstOrNull(predicate)

    fun action(form: FormElement, document: Document): String =
        form.absUrl("action").ifEmpty { document.location() }

    fun isMultipart(form: FormElement): Boolean =
        form.attr("enctype").equals("multipart/form-data", ignoreCase = true)

    private fun Element.isSubmit(): Boolean = when (normalName()) {
        "button" -> attr("type").lowercase().let { it.isEmpty() || it == "submit" }
        "input" -> attr("type").equals("submit", ignoreCase = true)
        else -> false
    }
}

/**
 * Časti stránky, ktoré nie sú ovládanie kyberie: text od používateľov (téma nodu, telá odpovedí, správy v pošte, Top K)
 * a zoznamy s cudzími nickmi a názvami nodov (last, odpovede, priatelia, people, K). Odkaz „conf“, SELF, tlačidlo logout
 * či formulár odtiaľ appka nikdy neberie – v príspevku ich môže ktokoľvek napísať.
 */
object UserContent {
    private const val WRITTEN = "#topic, .node_body, div.message, div.item"
    private const val LISTS = "div.last, div.user_sub_child, div.active_friend, div.user-list, div.module_your_k_nodes"

    /** Vnútri textu, ktorý napísal používateľ. */
    fun written(element: Element): Boolean = element.parents().any { it.`is`(WRITTEN) }

    /** Vnútri textu od používateľa alebo zoznamu s cudzími názvami. */
    fun foreign(element: Element): Boolean = element.parents().any { it.`is`(WRITTEN) || it.`is`(LISTS) }
}

enum class PageKind { LOGGED_IN, LOGGED_OUT, UNKNOWN }

object Session {
    /** Prihlásená stránka má vždy tlačidlo `event=logout` – mimo textu od používateľov. */
    fun isLoggedIn(document: Document): Boolean =
        document.select("[name=event][value=logout]").any { !UserContent.written(it) }

    /**
     * Za odhláseného považujeme len stránku s prihlasovacím formulárom. Chybová stránka,
     * údržba či ochrana proti botom je [PageKind.UNKNOWN] – session kvôli nej nezahadzujeme.
     */
    fun classify(document: Document): PageKind = when {
        isLoggedIn(document) -> PageKind.LOGGED_IN
        LoginFormParser.find(document) != null -> PageKind.LOGGED_OUT
        else -> PageKind.UNKNOWN
    }
}

/** Kyberia vie prihlásiť podľa nicku alebo podľa ID – niektoré nicky sa do poľa napísať nedajú. */
enum class LoginType(val value: String) { NAME("name"), ID("id") }

class LoginForm(
    val action: String,
    val fields: List<Pair<String, String>>,
    val usernameField: String,
    val passwordField: String,
    val charset: Charset,
    val multipart: Boolean,
    /** Názov rádia `name`/`id` a hodnoty, ktoré formulár naozaj ponúka. */
    val loginTypeField: String? = null,
    val loginTypes: Set<LoginType> = emptySet(),
) {
    fun supports(type: LoginType): Boolean = type == LoginType.NAME || type in loginTypes

    fun fill(username: String, password: String, type: LoginType = LoginType.NAME): List<Pair<String, String>> {
        // Typ prepíšeme, len keď ho formulár pozná; inak ostane, čo je na stránke predvolené.
        val chosenType = loginTypeField?.takeIf { type in loginTypes }
        return fields.filterNot { it.first == usernameField || it.first == chosenType } +
            listOfNotNull(chosenType?.let { it to type.value }) +
            (usernameField to username) +
            (passwordField to password)
    }
}

object LoginFormParser {

    private val USERNAME_TYPES = setOf("", "text", "email")

    /** Nájde POST formulár s heslom. Názvy polí nepredpokladá, číta ich zo stránky. */
    fun find(document: Document): LoginForm? {
        val form = Forms.find(document) { form -> form.elements().any { it.isPassword() } } ?: return null
        // Heslo cez GET by skončilo v URL a logoch – také niečo neodošleme.
        if (!form.attr("method").equals("post", ignoreCase = true)) return null
        val controls = form.elements()
        val passwordField = controls.firstOrNull { it.isPassword() }?.attr("name")
            ?.takeIf { it.isNotEmpty() } ?: return null
        val usernameField = controls.firstOrNull {
            it.normalName() == "input" &&
                it.attr("type").lowercase() in USERNAME_TYPES &&
                it.attr("name").isNotEmpty()
        }?.attr("name") ?: return null
        val fields = Forms.fields(form) + listOfNotNull(Forms.submitButton(form))
        // Rádiá s hodnotami „name“ a „id“ (na kyberii `login_type`).
        val typeRadios = controls.filter {
            it.normalName() == "input" && it.attr("type").equals("radio", ignoreCase = true) &&
                LoginType.entries.any { type -> type.value.equals(it.attr("value"), ignoreCase = true) }
        }
        val loginTypeField = typeRadios.firstOrNull()?.attr("name")?.takeIf { it.isNotEmpty() }
        val loginTypes = typeRadios.filter { it.attr("name") == loginTypeField }
            .mapNotNull { radio -> LoginType.entries.firstOrNull { it.value.equals(radio.attr("value"), ignoreCase = true) } }
            .toSet()
        return LoginForm(
            action = Forms.action(form, document),
            fields = fields,
            usernameField = usernameField,
            passwordField = passwordField,
            charset = document.charset(),
            multipart = Forms.isMultipart(form),
            loginTypeField = loginTypeField,
            loginTypes = loginTypes,
        )
    }

    private fun Element.isPassword() =
        normalName() == "input" && attr("type").equals("password", ignoreCase = true)
}
