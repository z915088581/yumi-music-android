package yumi.music;

/**
 * 主线程上每次请求都有独立的凭证。歌曲、列表下标甚至同一个歌单都可能被再次选中，
 * 所以不能依赖它们来判断异步结果是否仍然有效。各界面、播放服务分别持有自己的实例。
 */
public final class LatestRequest {
    private Ticket current;

    public Ticket begin() {
        return current = new Ticket();
    }

    public void cancel() {
        current = null;
    }

    public final class Ticket {
        private Ticket() {}

        public boolean isCurrent() {
            return current == this;
        }

        /** 包装后可在后台线程投递，在主线程执行时才检查，避免排队期间发生切歌。 */
        public Runnable guard(Runnable callback) {
            return () -> {
                if (isCurrent()) callback.run();
            };
        }
    }
}
