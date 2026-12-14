package yumi.music;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * 在仓库根目录运行，仅使用 JDK 和本机回环地址，可选传入实际音频文件：
 * javac -d build/test app/src/main/java/yumi/music/{AudioTransfer,TrackEnd}.java tests/AudioTransferTest.java
 * java -cp build/test yumi.music.AudioTransferTest
 */
public final class AudioTransferTest {
    interface Checked { void run() throws IOException; }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    private static void reject(Checked action) throws IOException {
        try { action.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("accepted incomplete or non-audio transfer");
    }

    private static void testEnd() {
        check(TrackEnd.decide(180_000, 30_000, false, false, false) == TrackEnd.RETRY, "first EOF");
        for (boolean single : new boolean[]{true, false}) {
            check(TrackEnd.decide(180_000, 30_000, false, true, single) == TrackEnd.FAILED, "second EOF");
            TrackEnd normal = single ? TrackEnd.REPEAT : TrackEnd.NEXT;
            check(TrackEnd.decide(30_000, 30_000, false, false, single) == normal, "short track");
            check(TrackEnd.decide(180_000, 30_000, true, false, single) == normal, "local file");
            check(TrackEnd.decide(0, 30_000, false, false, single) == normal, "unknown duration");
            check(TrackEnd.decide(180_000, 180_000, false, true, single) == normal, "recovered");
        }
    }

    public static void main(String[] args) throws Exception {
        testEnd();
        // 3 分钟 64 kbps，只有旧 160 kbps 估算的约四成。
        byte[] bytes = args.length == 0 ? new byte[180 * 8_000] : Files.readAllBytes(new File(args[0]).toPath());
        File dir = Files.createTempDirectory("audio-transfer").toFile();
        File file = new File(dir, "song.mp3");
        AudioTransfer.Publish publish = part -> AudioTransfer.publish(part, file);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                boolean full = path.equals("/full-range");
                boolean partial = path.equals("/partial");
                var h = exchange.getResponseHeaders();
                h.set("Content-Type", path.equals("/html") ? "text/html" : "application/octet-stream");
                if (full || partial) h.set("Content-Range", "bytes 0-" + (bytes.length - 1) + "/"
                        + (partial ? bytes.length * 2 : bytes.length));
                exchange.sendResponseHeaders(full || partial ? 206 : 200, path.equals("/chunked") ? 0 : bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            for (String path : new String[]{"/known", "/chunked", "/full-range"}) {
                AudioTransfer.fetch(base + path, file, 3000, 3000, null, publish);
                check(AudioTransfer.cached(file), "missing completion marker");
                check(Arrays.equals(bytes, Files.readAllBytes(file.toPath())), "changed bytes");
            }
            reject(() -> AudioTransfer.fetch(base + "/partial", file, 3000, 3000, null, publish));
            reject(() -> AudioTransfer.fetch(base + "/html", file, 3000, 3000, null, publish));
            reject(() -> AudioTransfer.fetch(base + "/known", file, 3000, 3000, null,
                    part -> { throw new IOException("cancelled before publication"); }));
            check(dir.list().length == 2 && AudioTransfer.cached(file), "lost cache or leftover temp");
            AudioTransfer.invalidate(file);
            check(!AudioTransfer.cached(file), "stale marker");
            for (long length : new long[]{bytes.length - 1, bytes.length + 1}) {
                reject(() -> AudioTransfer.copy(new ByteArrayInputStream(bytes), new ByteArrayOutputStream(), length, null));
            }
            reject(() -> AudioTransfer.copy(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), -1, null));
            reject(() -> AudioTransfer.copy(new ByteArrayInputStream("{}".getBytes()), new ByteArrayOutputStream(), 2, null));
            System.out.println("TrackEnd + AudioTransfer: OK (" + bytes.length + " bytes)");
        } finally {
            server.stop(0);
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }
}
