package yumi.music;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** javac -d build/test app/src/main/java/yumi/music/DownloadIndex.java tests/DownloadIndexTest.java
 *  java -cp build/test yumi.music.DownloadIndexTest */
public final class DownloadIndexTest {
    public static void main(String[] args) throws Exception {
        StringBuilder json = new StringBuilder("{\"items\":[");
        for (int i = 1; i <= 20_000; i++) {
            if (i > 1) json.append(',');
            json.append("{\"id\":").append(i).append(",\"name\":\"下载歌曲\",\"path\":\"content://media/").append(i).append("\"}");
        }
        String text = json.append("]}").toString();
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= 1024 * 1024) throw new AssertionError("fixture too small");
        var chunks = new ByteArrayInputStream(bytes) {
            @Override public int read(byte[] b, int offset, int count) {
                return super.read(b, offset, Math.min(count, 17));
            }
        };
        if (!text.equals(DownloadIndex.read(chunks))) throw new AssertionError("short read");
        try {
            DownloadIndex.read(new ByteArrayInputStream(new byte[]{(byte) 0xc3}));
            throw new AssertionError("invalid UTF-8 accepted");
        } catch (IOException expected) { }
        File dir = Files.createTempDirectory("download-index").toFile();
        File index = new File(dir, "index.json");
        File blocked = new File(dir, "blocked");
        try {
            DownloadIndex.write(index, "{}");
            DownloadIndex.write(index, text);
            if (!text.equals(DownloadIndex.read(index))) throw new AssertionError("large index changed");
            try {
                DownloadIndex.write(index, "a".repeat(8 * 1024 * 1024 + 1));
                throw new AssertionError("oversized index accepted");
            } catch (IOException expected) { }
            if (!text.equals(DownloadIndex.read(index))) throw new AssertionError("index lost on failed write");
            if (!blocked.mkdir()) throw new AssertionError("fixture");
            try {
                DownloadIndex.write(blocked, "new");
                throw new AssertionError("failed rename not reported");
            } catch (IOException expected) { }
            if (!blocked.isDirectory() || dir.list().length != 2) throw new AssertionError("replacement/cleanup");
            System.out.println("DownloadIndex: PASS (" + bytes.length + " bytes, short reads, invalid UTF-8, failed rename)");
        } finally {
            index.delete();
            blocked.delete();
            dir.delete();
        }
    }
}
