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

    public MapRegionDecoder() {
        super(Bitmap.Config.ARGB_8888);
    }

    @Override public Point init(Context context, Uri uri) throws Exception {
        Point size = super.init(context, uri);
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            tiles = MapTileCache.prepare(new File(uri.getPath()), size.x, size.y);
        }
        return size;
    }

    @Override public Bitmap decodeRegion(Rect rect, int sample) {
        if (tiles == null) return super.decodeRegion(rect, sample);
        Bitmap cached = tiles.read(rect, sample);
        if (cached != null) return cached;
        // Skia serializes reads internally. A queued tile may already be in memory
        // by the time the preceding read finishes, so check again after waiting.
        synchronized (original) {
            if (tiles.covers(rect)) {
                cached = tiles.read(rect, sample);
                if (cached != null) return cached;
            }
            return super.decodeRegion(rect, sample);
        }
    }

    @Override public void recycle() {
        if (tiles != null) tiles.close();
        super.recycle();
    }
}
