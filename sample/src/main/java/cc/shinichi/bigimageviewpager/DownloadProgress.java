package cc.shinichi.bigimageviewpager;

final class DownloadProgress {
    static final long FALLBACK_BYTES = 5L * 1024 * 1024;

    private DownloadProgress() {}

    static long parseContentLength(String header) {
        try {
            long length = Long.parseLong(header.trim());
            return length > 0 ? length : -1;
        } catch (Exception error) {
            return -1;
        }
    }

    static long expectedBytes(long contentLength) {
        return contentLength > 0 ? contentLength : FALLBACK_BYTES;
    }

    static int percent(long received, long expected) {
        // Keep 100% for a complete, validated map, even if the estimate was too small.
        return (int) Math.max(0, Math.min(99, received * 100.0 / expectedBytes(expected)));
    }
}
