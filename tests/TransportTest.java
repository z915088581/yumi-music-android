package yumi.music;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HttpsURLConnection;

/**
 * 只使用本地回环测试 HTTP；HTTPS 只检查策略和连接对象，不向服务器发请求。
 * javac -d build/test app/src/main/java/yumi/music/Transport.java tests/TransportTest.java
 * java -cp build/test yumi.music.TransportTest
 */
public final class TransportTest {
    interface Checked { void run() throws IOException; }
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static void reject(Checked test) throws IOException {
        try { test.run(); } catch (IOException expected) { return; }
        throw new AssertionError("unexpectedly accepted URL");
    }

    public static void main(String[] args) throws Exception {
        URL secure = new URL("https://example.invalid/one");
        HttpsURLConnection c = (HttpsURLConnection) Transport.openHttps(secure);
        try {
            check(c.getHostnameVerifier() == HttpsURLConnection.getDefaultHostnameVerifier(), "hostname");
            check(c.getSSLSocketFactory() == HttpsURLConnection.getDefaultSSLSocketFactory(), "TLS");
            check(!c.getInstanceFollowRedirects(), "write redirects");
        } finally {
            c.disconnect();
        }
        check(Transport.redirect(secure, "/two").getPath().equals("/two"), "relative");
        check(Transport.redirect(secure, "https://cdn.invalid/song").getHost().equals("cdn.invalid"), "CDN");
        reject(() -> Transport.redirect(secure, "http://cdn.invalid/song"));
        reject(() -> Transport.redirect(secure, null));
        reject(() -> Transport.openHttps(new URL("http://example.invalid/")));
        reject(() -> Transport.checked(new URL("file:/a"), true));
        reject(() -> Transport.checked(new URL("https://user@example.invalid/"), false));
        check(Transport.mediaUrl("http://cdn.invalid/song?a=1", false)
                .equals("https://cdn.invalid/song?a=1"), "legacy link");
        Transport.setGateway("music.local:36512/");
        check(Transport.gateway().equals("https://music.local:36512"), "default scheme");
        for (String addr : new String[]{"192.168.3.4", "10.0.0.5", "172.16.0.25", "172.31.255.254",
                "[fd12:3456::4]", "[::1]", "127.0.0.1"}) {
            String base = "http://" + addr + ":8080";
            Transport.setGateway(base);
            URL u = new URL(base + "/one");
            check(Transport.checked(u, true) == u, "configured IP");
            check(Transport.redirect(u, "/two").getPath().equals("/two"), "same origin");
            check(Transport.mediaUrl(base + "/song", true).equals(base + "/song"), "custom media");
            reject(() -> Transport.checked(u, false));
            reject(() -> Transport.openHttps(u));
            reject(() -> Transport.redirect(secure, u.toString()));
            reject(() -> Transport.redirect(u, "http://" + addr + ":9090/"));
            reject(() -> Transport.redirect(u, "http://192.168.99.99:8080/a"));
            Transport.setGateway("");
            reject(() -> Transport.checked(u, true));
        }
        for (String addr : new String[]{"example.invalid", "music.local", "192.0.2.1", "172.32.0.1",
                "192.168.0.100.invalid", "10.1", "10.0.00.1", "10.0.1.333", "[2001:db8::1]"}) {
            String base = "http://" + addr;
            Transport.setGateway(base);
            reject(() -> Transport.checked(new URL(base + "/one"), true));
        }
        AtomicInteger count = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                if ("/ok".equals(path)) {
                    exchange.sendResponseHeaders(204, -1);
                } else {
                    String location = "/loop".equals(path) ? "/loop" : "/ok";
                    exchange.getResponseHeaders().set("Location", location);
                    exchange.sendResponseHeaders(302, -1);
                }
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Transport.setGateway(base);
            Transport.Configure setup = (conn, original) -> {
                check(original && !conn.getInstanceFollowRedirects(), "manual redirect");
                conn.setConnectTimeout(2000);
                conn.setReadTimeout(2000);
            };
            reject(() -> Transport.get(base, false, setup));
            check(count.get() == 0, "unexpected request");
            HttpURLConnection got = Transport.get(base + "/start", true, setup);
            try {
                check(got.getResponseCode() == 204 && count.get() == 2, "GET redirect");
            } finally {
                got.disconnect();
            }
            reject(() -> Transport.get(base + "/loop", true, setup));
            check(count.get() == 8, "redirect limit");
            System.out.println("Transport: OK (offline + loopback only)");
        } finally {
            Transport.setGateway("");
            server.stop(0);
        }
    }
}
