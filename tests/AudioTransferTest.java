package yumi.music;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * 在仓库根目录运行，仅使用 JDK 和本机回环地址，可选传入实际音频文件：
 * javac -d build/test app/src/main/java/yumi/music/{Transport,AudioTransfer,TrackEnd}.java tests/AudioTransferTest.java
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
        for (long preview : new long[]{30_000, 44_999, 45_000, 59_999, 60_000, 90_000}) {
            check(TrackEnd.decide(180_000, preview, false, false, false) == TrackEnd.RETRY, "first EOF");
            check(TrackEnd.decide(180_000, preview, false, true, true) == TrackEnd.FAILED, "repeat preview");
        }
        check(TrackEnd.tooShort(60_000, 5_000), "short expectation can also be truncated");
        check(TrackEnd.tooShort(30_000, 20_000), "incomplete short song");
        check(!TrackEnd.tooShort(60_000, 59_000), "rounding");
        check(!TrackEnd.tooShort(180_000, 178_000), "encoder padding");
        check(!TrackEnd.tooShort(5_000, 5_000), "full short song");
        check(!TrackEnd.tooShort(180_000, -1), "unknown duration");
        for (boolean single : new boolean[]{true, false}) {
            check(TrackEnd.decide(180_000, 30_000, false, true, single) == TrackEnd.FAILED, "second EOF");
            TrackEnd normal = single ? TrackEnd.REPEAT : TrackEnd.NEXT;
            check(TrackEnd.decide(30_000, 30_000, false, false, single) == normal, "short track");
            check(TrackEnd.decide(180_000, 30_000, true, false, single) == normal, "local file");
            check(TrackEnd.decide(0, 30_000, false, false, single) == normal, "unknown duration");
            check(TrackEnd.decide(180_000, 180_000, false, true, single) == normal, "recovered");
        }
    }

    private static void testPrefetch(File file) throws IOException {
        AudioTransfer.Prefetch stale = AudioTransfer.beginPrefetch(file);
        check(stale != null && stale.active(), "start prefetch");
        check(AudioTransfer.beginPrefetch(file) == null, "duplicate prefetch");
        AudioTransfer.invalidate(file);
        File part = File.createTempFile("late", ".part", file.getParentFile());
        try (AudioTransfer.Prefetch current = AudioTransfer.beginPrefetch(file)) {
            Files.writeString(part.toPath(), "old");
            check(!stale.publish(part) && !AudioTransfer.cached(file), "stale publication after invalidation");
            stale.close();
            check(current.active(), "late cleanup removed replacement ticket");
            Files.writeString(part.toPath(), "new");
            check(current.publish(part) && AudioTransfer.cached(file), "replacement not published");
        } finally {
            part.delete();
        }
        AudioTransfer.invalidate(file);
        try (AudioTransfer.Prefetch background = AudioTransfer.beginPrefetch(file)) {
            Files.writeString(part.toPath(), "foreground");
            AudioTransfer.publish(part, file);
            AudioTransfer.invalidate(file);
            check(!background.active() && !background.publish(part), "prefetch outlived foreground write");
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
            Transport.setGateway(base);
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
            testPrefetch(file);
            for (String text : new String[]{"  \r\n<html>error</html>", "\ufeff   {\"error\":1}", "\t[]"}) {
                byte[] body = text.getBytes(StandardCharsets.UTF_8);
                // BOM 和正文分别落入不同的 read 调用。
                var fragmented = new ByteArrayInputStream(body) {
                    @Override public int read(byte[] b, int off, int len) {
                        return super.read(b, off, Math.min(1, len));
                    }
                };
                reject(() -> AudioTransfer.copy(fragmented, new ByteArrayOutputStream(), -1, null));
            }
            for (long length : new long[]{bytes.length - 1, bytes.length + 1}) {
                reject(() -> AudioTransfer.copy(new ByteArrayInputStream(bytes), new ByteArrayOutputStream(), length, null));
            }
            reject(() -> AudioTransfer.copy(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), -1, null));
            reject(() -> AudioTransfer.copy(new ByteArrayInputStream("{}".getBytes()), new ByteArrayOutputStream(), 2, null));
            System.out.println("TrackEnd + AudioTransfer: OK (" + bytes.length + " bytes)");
        } finally {
            Transport.setGateway("");
            server.stop(0);
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }
}
