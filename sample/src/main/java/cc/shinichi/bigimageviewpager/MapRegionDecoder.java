package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.net.Uri;

import java.io.File;

import cc.shinichi.library.view.subsampling.decoder.SkiaImageRegionDecoder;

public final class MapRegionDecoder extends SkiaImageRegionDecoder {
    private MapTileCache tiles;
    private final Object original = new Object();

    @Override public Point init(Context context, Uri uri) throws Exception {
        Point size = super.init(context, uri);
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            tiles = MapTileCache.prepare(context.getCacheDir(), new File(uri.getPath()), size.x, size.y);
        }
        return size;
    }

    @Override public Bitmap decodeRegion(Rect rect, int sample) {
        if (tiles == null) return super.decodeRegion(rect, sample);
        Bitmap cached = tiles.read(rect, sample);
        if (cached != null) return cached;
        // Skia serializes reads internally. A queued tile may already be on disk
        // by the time the preceding read finishes, so check again after waiting.
        synchronized (original) {
            cached = tiles.read(rect, sample);
            if (cached != null) return cached;
            int initial = tiles.initialSample(rect, sample);
            if (initial < sample) {
                try {
                    tiles.preview(super.decodeRegion(rect, initial), initial);
                    cached = tiles.read(rect, sample);
                    if (cached != null) return cached;
                } catch (OutOfMemoryError ignored) {
                    // The regular overview is smaller and can still be displayed.
                }
            }
            Bitmap bitmap = super.decodeRegion(rect, sample);
            tiles.rememberOverview(rect, sample, bitmap);
            return bitmap;
        }
    }
}
