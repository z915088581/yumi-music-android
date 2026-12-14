package yumi.music;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** 同目录写临时文件，完整落盘后再替换。不能先截断唯一的下载索引。 */
final class DownloadIndex {
    // 老车机内存有限。超限时整次失败并保留原文件，不能截取前缀或写出无法重读的索引。
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private DownloadIndex() {}

    private static void checkSize(long size) throws IOException {
        if (size > MAX_BYTES) throw new IOException("下载索引过大");
    }

    static String read(File file) throws IOException {
        checkSize(file.length());
        try (FileInputStream in = new FileInputStream(file)) {
            return read(in);
        }
    }

    static String read(InputStream input) throws IOException {
        // 损坏的 UTF-8 必须让上层停止写回，不能静默替换字符。
        InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder());
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        int n;
        while ((n = reader.read(buffer)) != -1) {
            checkSize(text.length() + n);
            text.append(buffer, 0, n);
        }
        return text.toString();
    }

    static void write(File file, String text) throws IOException {
        checkSize(text.length());
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        checkSize(bytes.length);
        File temp = File.createTempFile("index-", ".tmp", file.getParentFile());
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!temp.renameTo(file)) throw new IOException("替换下载索引失败");
        } finally {
            temp.delete();
        }
    }
}
