package yumi.music.app.scan

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * 只给“局域网扫码请求”绑定 Wi-Fi / 有线网络：不调用 bindProcessToNetwork，
 * 避免把同进程的云端中继、账号同步也绑到无外网的车机热点上。
 */
internal object LanNetworkBinder {
    @Volatile
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * 若是局域网 HTTP 地址且当前存在 Wi-Fi/有线网络，返回已绑定该网络的 Socket；
     * 不是局域网地址或没有局域网网卡时返回 null，由调用方走系统默认网络。
     */
    fun openSocket(url: URL, timeoutMs: Int): Socket? {
        if (!url.protocol.equals("http", ignoreCase = true)) return null
        val host = url.host.orEmpty()
        if (!isLanHost(host)) return null
        // 回环地址不需要绑定局域网网卡，交给系统默认路由。
        if (host.equals("localhost", true) || host == "127.0.0.1" || host == "::1" || host == "[::1]") return null
        val ctx = appContext ?: return null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val network = findLanNetwork(cm) ?: return null
        val socket = Socket()
        try {
            network.bindSocket(socket)
            val port = if (url.port > 0) url.port else 80
            socket.connect(InetSocketAddress(host, port), timeoutMs.coerceAtLeast(1000))
            socket.soTimeout = timeoutMs.coerceAtLeast(1000)
            return socket
        } catch (t: Throwable) {
            runCatching { socket.close() }
            throw t
        }
    }

    /** 只把私网 IPv4 / 回环 / 本机 mDNS 当车机或 TV 局域网地址。 */
    fun isLanHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.isEmpty()) return false
        if (h == "localhost" || h == "::1" || h == "[::1]") return true
        val literal = parseIpv4(h)
        if (literal != null) return isPrivateIpv4(literal)
        return try {
            val addrs = InetAddress.getAllByName(h)
            addrs.isNotEmpty() && addrs.all { a ->
                a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress
            }
        } catch (_: Throwable) {
            // mDNS 名称可能在解析瞬间失败，仍允许 .local 走局域网绑定尝试。
            h.endsWith(".local")
        }
    }

    private fun parseIpv4(host: String): InetAddress? {
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return null
        return runCatching { InetAddress.getByName(host) }.getOrNull()
    }

    private fun isPrivateIpv4(addr: InetAddress): Boolean {
        val a = addr as? Inet4Address ?: return false
        return a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress
    }

    private fun findLanNetwork(cm: ConnectivityManager): Network? {
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val lanList = networks.filter { net ->
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: return@filter false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        if (lanList.isEmpty()) return null
        val active = cm.activeNetwork
        if (active != null && lanList.contains(active)) return active
        // 优先选拿到局域网 IPv4 的 Wi-Fi（排除尚未拿到地址的瞬时网络）。
        return lanList.firstOrNull { hasSiteLocalIpv4(cm.getLinkProperties(it)) } ?: lanList.first()
    }

    private fun hasSiteLocalIpv4(lp: LinkProperties?): Boolean {
        val addrs = lp?.linkAddresses ?: return false
        return addrs.any { la ->
            val a = la.address
            a is Inet4Address && (a.isSiteLocalAddress || a.isLinkLocalAddress)
        }
    }
}
