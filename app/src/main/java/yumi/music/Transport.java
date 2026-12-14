package yumi.music;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.Locale;

/** 使用平台的 HTTPS 默认设置。只有明确配置的局域网网关可以用 HTTP 读取。 */
final class Transport {
    private Transport() {}

    private static volatile String gateway = "";

    static void setGateway(String input) {
        String base = input == null ? "" : input.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!base.isEmpty() && !base.contains("://")) base = "https://" + base;
        gateway = base;
    }

    static String gateway() { return gateway; }

    // 不按域名后缀猜测局域网，也不先解析 DNS 再重新连接。仅接受规范的数字地址。
    private static boolean privateAddress(String host) {
        if (host.startsWith("[")) {
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals("[::1]") || h.matches("\\[f[cd][0-9a-f]{2}:[0-9a-f:]+\\]");
        }
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) return false;
        }
        int first = Integer.parseInt(parts[0]), second = Integer.parseInt(parts[1]);
        return first == 10 || first == 127 || (first == 172 && second >= 16 && second <= 31)
                || (first == 192 && second == 168);
    }

    private static int port(URL url) {
        return url.getPort() == -1 ? url.getDefaultPort() : url.getPort();
    }

    private static boolean sameOrigin(URL a, URL b) {
        return a.getProtocol().equalsIgnoreCase(b.getProtocol())
                && a.getHost().equalsIgnoreCase(b.getHost()) && port(a) == port(b);
    }

    private static boolean localGateway(URL url) {
        String base = gateway;
        if (base.isEmpty() || !"http".equals(url.getProtocol())) return false;
        try {
            URL configured = new URL(base);
            return configured.getUserInfo() == null && configured.toURI().getHost() != null
                    && privateAddress(configured.getHost()) && sameOrigin(configured, url);
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 公开音源返回的旧 HTTP 链接只尝试 HTTPS，不因 TLS 错误降级。 */
    static String mediaUrl(String value, boolean custom) {
        if (value == null || value.isEmpty()) return "";
        try {
            URL url = new URL(value);
            if (custom && localGateway(url)) return checked(url, true).toExternalForm();
            if ("http".equals(url.getProtocol())) {
                url = new URL("https" + value.substring(value.indexOf(':')));
            }
            return checked(url, false).toExternalForm();
        } catch (IOException ignored) {
            return "";
        }
    }

    static URL checked(URL url, boolean allowGateway) throws IOException {
        if (url.getHost().isEmpty() || url.getUserInfo() != null || port(url) <= 0
                || port(url) > 65535 || url.toExternalForm().contains("\\")) {
            throw new IOException("无效的网络地址");
        }
        if ("https".equals(url.getProtocol()) || (allowGateway && localGateway(url))) return url;
        throw new IOException("请使用 HTTPS；HTTP 仅支持已配置的局域网 IP 和端口");
    }

    /** 写入不自动重放请求体。HTTPS 的证书链、主机名和协议版本由 Android 校验。 */
    static HttpURLConnection openHttps(URL url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) checked(url, false).openConnection();
        c.setInstanceFollowRedirects(false);
        return c;
    }

    interface Configure {
        void apply(HttpURLConnection conn, boolean originalOrigin) throws IOException;
    }

    static URL redirect(URL current, String location) throws IOException {
        if (location == null || location.isEmpty()) throw new IOException("跳转缺少 Location");
        // HTTPS 永不回退；局域网明文请求也不能跳往不同的明文主机或端口。
        URL next = new URL(current, location);
        return checked(next, "http".equals(current.getProtocol()) && sameOrigin(current, next));
    }

    /** 跟随 GET 跳转时逐跳检查协议；只有成功返回的连接由调用方关闭。 */
    static HttpURLConnection get(String value, boolean allowGateway, Configure configure)
            throws IOException {
        URL first = checked(new URL(value), allowGateway);
        URL url = first;
        for (int hop = 0; hop <= 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) ("http".equals(url.getProtocol())
                    ? url.openConnection(Proxy.NO_PROXY) : url.openConnection());
            boolean keep = false;
            try {
                c.setInstanceFollowRedirects(false);
                configure.apply(c, sameOrigin(first, url));
                int status = c.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    url = redirect(url, c.getHeaderField("Location"));
                    continue;
                }
                keep = true;
                return c;
            } finally {
                if (!keep) c.disconnect();
            }
        }
        throw new IOException("跳转次数过多");
    }
}
