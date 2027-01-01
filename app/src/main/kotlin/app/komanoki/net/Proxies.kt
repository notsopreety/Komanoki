package app.komanoki.net

import app.komanoki.data.Settings
import java.io.IOException
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import okhttp3.Credentials

enum class ProxyKind(val label: String) { None("None"), Http("HTTP"), Socks("SOCKS") }

/** Sends everything through the user's proxy. Read at each connection, so changes count at once. */
class Proxies(private val settings: Settings, private val password: () -> String) : ProxySelector() {
    private val system = getDefault()
    private val on get() = settings.state.value.let { it.proxyKind != ProxyKind.None && it.proxyHost.isNotBlank() && it.proxyPort in 1..65535 }

    override fun select(uri: URI): List<Proxy> {
        val s = settings.state.value
        if (!on || uri.host == "localhost" || uri.host == "127.0.0.1") return system?.select(uri) ?: listOf(Proxy.NO_PROXY)
        return listOf(Proxy(if (s.proxyKind == ProxyKind.Http) Proxy.Type.HTTP else Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(s.proxyHost, s.proxyPort)))
    }

    override fun connectFailed(uri: URI?, address: SocketAddress?, e: IOException?) { system?.connectFailed(uri, address, e) }

    /** HTTP proxies ask in the request itself. */
    val http = okhttp3.Authenticator { _, response ->
        val s = settings.state.value
        // Asked again after an answer means the answer was wrong.
        if (s.proxyUser.isEmpty() || response.request.header("Proxy-Authorization") != null) null
        else response.request.newBuilder().header("Proxy-Authorization", Credentials.basic(s.proxyUser, password())).build()
    }

    /** SOCKS proxies are asked through Java, and only ours gets the answer. */
    fun install() = Authenticator.setDefault(object : Authenticator() {
        override fun getPasswordAuthentication(): PasswordAuthentication? {
            val s = settings.state.value
            return if (on && s.proxyUser.isNotEmpty() && requestingHost == s.proxyHost && requestingPort == s.proxyPort) PasswordAuthentication(s.proxyUser, password().toCharArray()) else null
        }
    })
}
