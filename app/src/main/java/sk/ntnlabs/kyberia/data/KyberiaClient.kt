package sk.ntnlabs.kyberia.data

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import sk.ntnlabs.kyberia.UrlPolicy

/** Stiahnutá a rozparsovaná stránka kyberie. */
class Page(val url: String, val code: Int, val document: Document)

/** Jediný vstup appky na kyberiu: GET stránky a POST formulára, nič iné. */
class KyberiaClient(cookieJar: CookieJar, userAgent: String) {

    // Každá požiadavka vrátane presmerovaní ide len na kyberiu; inam sa ani neodošle.
    private val http = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .callTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (!UrlPolicy.isInternal(request.url.toString())) throw IOException("Mimo kyberie: ${request.url.host}")
            chain.proceed(request.newBuilder().header("User-Agent", userAgent).build())
        }
        .build()

    /** Pre obrázky (avatary): ten istý klient – cookies, UA aj obmedzenie na kyberiu. */
    val imageCallFactory: Call.Factory = http

    suspend fun get(url: String): Page = execute(Request.Builder().url(url).get())

    /** Krátka textová odpoveď (AJAX endpoint), bez parsovania HTML – najviac [MAX_TEXT_BYTES]. */
    suspend fun getText(url: String): String = call(Request.Builder().url(url).get()) { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        val charset = response.body.contentType()?.charset() ?: Charsets.UTF_8
        LimitedInputStream(response.body.byteStream(), MAX_TEXT_BYTES).readBytes().toString(charset)
    }

    /**
     * Odošle formulár tak, ako by ho poslal prehliadač (urlencoded alebo multipart podľa `enctype`).
     * [oneShot]: OkHttp požiadavku po chybe spojenia znova neodošle – pre akcie, ktoré nesmú prebehnúť dvakrát.
     */
    suspend fun postForm(
        url: String,
        fields: List<Pair<String, String>>,
        charset: Charset,
        multipart: Boolean,
        oneShot: Boolean = false,
    ): Page {
        val form = if (multipart) {
            MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                fields.forEach { (name, value) -> addFormDataPart(name, value) }
            }.build()
        } else {
            FormBody.Builder(charset).apply {
                fields.forEach { (name, value) -> add(name, value) }
            }.build()
        }
        val body = if (oneShot) OneShotBody(form) else form
        return execute(Request.Builder().url(url).post(body))
    }

    private suspend fun execute(builder: Request.Builder): Page = call(builder) { response ->
        // Aj stránku „nemáš práva“ (napr. po odhlásení) chceme rozparsovať, chyba je len 5xx.
        if (response.code >= 500) throw IOException("HTTP ${response.code}")
        val finalUrl = response.request.url.toString()
        val charset = response.body.contentType()?.charset()?.name()
        // Obrovská alebo pokazená odpoveď nesmie appku zložiť na pamäť – nad strop je to chyba ako výpadok siete.
        if (response.body.contentLength() > MAX_PAGE_BYTES) throw PageTooLargeException()
        val body = LimitedInputStream(response.body.byteStream(), MAX_PAGE_BYTES)
        Page(finalUrl, response.code, Jsoup.parse(body, charset, finalUrl))
    }

    private suspend fun <T> call(builder: Request.Builder, read: (Response) -> T): T = withContext(Dispatchers.IO) {
        val request = builder.build()
        if (!UrlPolicy.isInternal(request.url.toString())) throw IOException("Mimo kyberie: ${request.url.host}")
        http.newCall(request).execute().use(read)
    }
}

private const val MAX_PAGE_BYTES = 6L * 1024 * 1024
private const val MAX_TEXT_BYTES = 64L * 1024

/** Stránka kyberie nad strop – appka ju nesťahuje celú (pamäť), dá sa otvoriť na webe. */
class PageTooLargeException : IOException("Stránka je priveľká – otvor ju na webe")

/** Číta najviac [limit] bajtov; dlhší vstup je [PageTooLargeException] (nie potichu orezaný). */
class LimitedInputStream(private val input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int = input.read().also { if (it >= 0) counted(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) counted(it.toLong()) }

    override fun skip(n: Long): Long = input.skip(n).also { counted(it) }

    private fun counted(bytes: Long) {
        count += bytes
        if (count > limit) throw PageTooLargeException()
    }
}

/** Telo, ktoré OkHttp po zlyhaní spojenia znova neodošle (`isOneShot`). */
private class OneShotBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
    override fun isOneShot() = true
}
