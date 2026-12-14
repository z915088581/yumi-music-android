package yumi.music;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;

import java.io.IOException;

/** 传输成功不等于拿到了音频。发布下载或预缓存之前，至少要能读到音轨的首个样本。 */
final class AudioVerifier {
    private AudioVerifier() {}

    static void verify(Context app, String path, long expectedMs) throws IOException {
        Uri uri = path.startsWith("content://") ? Uri.parse(path) : null;
        long actualMs = audioDuration(app, path, uri);
        // 已确认有音频样本，但部分容器没有轨道时长。再尝试文件级元数据，仍未知时不猜码率。
        if (actualMs <= 0 && expectedMs > 0) actualMs = metadataDuration(app, path, uri);
        if (actualMs > 0 && TrackEnd.tooShort(expectedMs, actualMs)) {
            throw new IOException("文件不完整（仅 " + actualMs / 1000 + " 秒）");
        }
    }

    private static long audioDuration(Context app, String path, Uri uri) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            if (uri != null) extractor.setDataSource(app, uri, null);
            else extractor.setDataSource(path);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat track = extractor.getTrackFormat(i);
                String mime = track.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                extractor.selectTrack(i);
                if (extractor.getSampleTrackIndex() == i
                        && (Build.VERSION.SDK_INT < 28 || extractor.getSampleSize() > 0)) {
                    return track.containsKey(MediaFormat.KEY_DURATION)
                            ? track.getLong(MediaFormat.KEY_DURATION) / 1000L : -1;
                }
                extractor.unselectTrack(i);
            }
        } catch (RuntimeException | IOException e) {
            throw new IOException("无法读取音频", e);
        } finally {
            extractor.release();
        }
        throw new IOException("文件中没有有效音频");
    }

    private static long metadataDuration(Context app, String path, Uri uri) {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            if (uri != null) metadata.setDataSource(app, uri);
            else metadata.setDataSource(path);
            return Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (RuntimeException ignored) {
            return -1;
        } finally {
            try { metadata.release(); } catch (Exception ignored) { }
        }
    }
}
