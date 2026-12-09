package sk.ntnlabs.kyberia.data

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Klient len pre obrázky a náhľady videí z cudzích stránok – a len keď ich používateľ v nastaveniach
 * zapne (predvolene nie). Úplne oddelený od kyberie: bez cookies (session nikdy nejde inam), len https
 * a len verejné adresy – odkaz v príspevku nesmie z telefónu urobiť sondu do domácej siete ([PublicAddress]).
 */
object ExternalHttp {

    private const val MAX_REDIRECTS = 5

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        // Mená sa preložia len na verejné adresy; IP napísanú priamo v odkaze OkHttp do DNS nepošle – tú kontroluje [follow].
        .dns(PublicDns)
        // Presmerovania rieši [follow] – každý krok prejde tou istou kontrolou ako prvý odkaz.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(::follow)
        .build()

    private fun follow(chain: Interceptor.Chain): Response {
        var request = chain.request()
        repeat(MAX_REDIRECTS + 1) {
            allowed(request.url)
            val response = chain.proceed(request)
            val next = response.header("Location")?.takeIf { response.isRedirect }?.let(response.request.url::resolve)
                ?: return response
            response.close()
            request = request.newBuilder().url(next).build()
        }
        throw IOException("Cudzí obrázok: priveľa presmerovaní")
    }

    private fun allowed(url: HttpUrl) {
        // Aj pri presmerovaní – nešifrovane nič.
        if (!url.isHttps) throw IOException("Cudzí obrázok len cez https")
        if (PublicAddress.isIpLiteral(url.host) && !PublicAddress.isPublic(InetAddress.getByName(url.host))) {
            throw IOException("Cudzí obrázok: súkromná adresa")
        }
    }

    /**
     * Meno s čo i len jednou súkromnou adresou sa odmietne celé (nie len vyfiltruje). Pripojenie potom použije práve
     * tieto overené adresy – nový lookup nie je, takže ani DNS rebinding.
     */
    private object PublicDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.isEmpty() || !addresses.all(PublicAddress::isPublic)) {
                throw UnknownHostException("Cudzí obrázok: $hostname nemá len verejné adresy")
            }
            return addresses
        }
    }
}

/** Verejná adresa v internete – nie lokálna sieť, loopback, link-local, CGNAT ani rezervované rozsahy. */
object PublicAddress {

    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Host v URL je IP adresa (IPv4 alebo IPv6 bez zátvoriek), nie meno – vtedy sa DNS nepýta. */
    fun isIpLiteral(host: String): Boolean = IPV4.matches(host) || ':' in host

    fun isPublic(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val b = address.address.map { it.toInt() and 0xFF }
        return when (address) {
            is Inet4Address -> when {
                b[0] == 0 -> false // 0.0.0.0/8
                b[0] == 100 && b[1] in 64..127 -> false // 100.64.0.0/10 CGNAT
                b[0] == 192 && b[1] == 0 && b[2] == 0 -> false // 192.0.0.0/24
                b[0] == 198 && b[1] in 18..19 -> false // 198.18.0.0/15
                b[0] >= 240 -> false // 240.0.0.0/4 a broadcast
                else -> true
            }
            is Inet6Address -> when {
                (b[0] and 0xFE) == 0xFC -> false // fc00::/7 (ULA – lokálna sieť)
                b.take(12) == listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF) ->
                    isPublic(InetAddress.getByAddress(address.address.copyOfRange(12, 16))) // ::ffff:a.b.c.d
                else -> true
            }
            else -> false
        }
    }
}
