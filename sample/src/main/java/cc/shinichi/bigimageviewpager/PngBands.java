package cc.shinichi.bigimageviewpager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * PNG has a single compressed stream. Keep short independently decodable strips in
 * RAM by splitting only at a row that does not depend on the row above (None/Sub).
 * Preserve the original filters, palette, transparency and colour information.
 * See https://www.w3.org/TR/png-3/#9Filters
 */
final class PngBands {
    private static final long MAGIC = 0x89504e470d0a1a0aL;
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;
    private static final int ROWS = 192;
    private static final int MAX_META = 128 * 1024;
    private final ArrayList<Band> bands = new ArrayList<>();
    private volatile boolean closed;
    private boolean finished;
    private int bytes;

    private static final class Band {
        final int top, bottom;
        final byte[] png;
        Band(int top, int bottom, byte[] png) {
            this.top = top;
            this.bottom = bottom;
            this.png = png;
        }
    }

    synchronized void close() {
        closed = true;
        bands.clear();
        notifyAll();
    }

    int build(File file, int width, int height, long limit) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            if (in.readLong() != MAGIC || in.readInt() != 13 || in.readInt() != IHDR) return 0;
            byte[] header = new byte[13];
            in.readFully(header);
            in.readInt();
            int depth = header[8], type = header[9];
            int channels = type == 2 ? 3 : type == 6 ? 4 : type == 4 ? 2 : type == 0 || type == 3 ? 1 : 0;
            if (channels == 0 || depth <= 0 || depth > 16 || header[10] != 0 || header[11] != 0
                    || header[12] != 0 || intAt(header, 0) != width || intAt(header, 4) != height) return 0;
            ByteArrayOutputStream extra = new ByteArrayOutputStream();
            DataOutputStream metadata = new DataOutputStream(extra);
            int len;
            while (true) {
                len = in.readInt();
                int chunk = in.readInt();
                if (len < 0 || len > file.length()) return 0;
                if (chunk == IDAT) break;
                if (chunk == IEND || chunk == 0x6163544c) return 0; // No animated images.
                // PLTE, tRNS, iCCP, gAMA, sRGB and cHRM, no text, thumbnails or Exif.
                if (chunk == 0x504c5445 || chunk == 0x74524e53 || chunk == 0x69434350
                        || chunk == 0x67414d41 || chunk == 0x73524742 || chunk == 0x6348524d) {
                    if (len > MAX_META - extra.size()) return 0;
                    byte[] payload = new byte[len];
                    in.readFully(payload);
                    metadata.writeInt(len);
                    metadata.writeInt(chunk);
                    metadata.write(payload);
                    metadata.writeInt(in.readInt());
                } else if (in.skipBytes(len + 4) != len + 4) return 0;
            }
            byte[] row = new byte[1 + (width * depth * channels + 7) / 8];
            Inflater inflater = new Inflater();
            try (DataInputStream rows = new DataInputStream(
                    new InflaterInputStream(new Idat(in, len), inflater, 32 * 1024))) {
                Deflater deflater = new Deflater(Deflater.BEST_SPEED);
                try {
                    ByteArrayOutputStream raw = new ByteArrayOutputStream();
                    DeflaterOutputStream out = new DeflaterOutputStream(raw, deflater, 16384);
                    int start = 0;
                    for (int y = 0; y <= height; y++) {
                        if (closed || bytes + raw.size() > limit || raw.size() > limit / 3) break;
                        if (y < height) rows.readFully(row);
                        // Prefer boundaries that line up with the 2x, 4x and 8x sample grids.
                        boolean split = y - start >= ROWS && ((y & 7) == 0 || y - start >= 2 * ROWS)
                                && (row[0] == 0 || row[0] == 1);
                        if (y == height || split) {
                            out.finish();
                            byte[] png = encode(header, extra, y - start, raw.toByteArray());
                            if (bytes + png.length > limit) break;
                            synchronized (this) {
                                if (closed) break;
                                bands.add(new Band(start, y, png));
                                bytes += png.length;
                                notifyAll();
                            }
                            if (y == height) break;
                            start = y;
                            deflater.reset();
                            raw.reset();
                            // API 21 keeps a separate "done" flag in the stream after finish().
                            out = new DeflaterOutputStream(raw, deflater, 16384);
                        }
                        out.write(row);
                    }
                } finally { deflater.end(); }
            } finally { inflater.end(); }
        } finally {
            synchronized (this) {
                finished = true;
                notifyAll();
            }
        }
        return bytes;
    }

    private static int intAt(byte[] b, int i) {
        return b[i] << 24 | (b[i + 1] & 255) << 16 | (b[i + 2] & 255) << 8 | b[i + 3] & 255;
    }

    private static byte[] encode(byte[] header, ByteArrayOutputStream extra, int height, byte[] payload)
            throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream(payload.length + extra.size() + 57);
        DataOutputStream out = new DataOutputStream(result);
        out.writeLong(MAGIC);
        for (int i = 0; i < 4; i++) header[7 - i] = (byte) (height >>> (i * 8));
        chunk(out, IHDR, header);
        extra.writeTo(out);
        chunk(out, IDAT, payload);
        chunk(out, IEND, new byte[0]);
        return result.toByteArray();
    }

    private static void chunk(DataOutputStream out, int type, byte[] payload) throws IOException {
        out.writeInt(payload.length);
        out.writeInt(type);
        out.write(payload);
        CRC32 crc = new CRC32();
        for (int i = 3; i >= 0; i--) crc.update(type >>> (8 * i));
        crc.update(payload);
        out.writeInt((int) crc.getValue());
    }

    /** Present the consecutive IDAT payloads as one stream, skipping length, type and CRC. */
    private static final class Idat extends InputStream {
        private final DataInputStream input;
        private int left;
        Idat(DataInputStream input, int left) { this.input = input; this.left = left; }
        @Override public int read(byte[] dst, int offset, int size) throws IOException {
            if (size == 0) return 0;
            while (left == 0) {
                input.readInt();
                int length = input.readInt();
                if (input.readInt() != IDAT || length < 0) return -1;
                left = length;
            }
            int count = Math.min(size, left);
            input.readFully(dst, offset, count);
            left -= count;
            return count;
        }
        @Override public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 0 ? -1 : b[0] & 255;
        }
    }

    synchronized boolean covers(int bottom) {
        return !bands.isEmpty() && bands.get(bands.size() - 1).bottom >= bottom;
    }

    // A zoom can reach the next strip just before the builder publishes it. Read the
    // available rows immediately and allow a short catch-up, never on the UI thread.
    private synchronized Band band(int index, long deadline) throws InterruptedException {
        while (index >= bands.size() && !closed && !finished) {
            long remaining = deadline - SystemClock.elapsedRealtime();
            if (remaining <= 0) return null;
            wait(remaining);
        }
        return index < bands.size() ? bands.get(index) : null;
    }

    Bitmap read(Rect rect, int sample) {
        int index = 0;
        synchronized (this) {
            if (bands.isEmpty()) return null;
            int ready = bands.get(bands.size() - 1).bottom;
            if (ready < rect.bottom && (finished || rect.top == 0 || rect.top >= ready)) return null;
            while (index < bands.size() && bands.get(index).bottom <= rect.top) index++;
        }
        long deadline = SystemClock.elapsedRealtime() + 400;
        Bitmap output = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            int w = (rect.width() + sample - 1) / sample, h = (rect.height() + sample - 1) / sample;
            output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            for (int y = rect.top; y < rect.bottom;) {
                Band b = band(index++, deadline);
                if (b == null) {
                    output.recycle();
                    return null;
                }
                y = b.bottom;
                int top = Math.max(b.top, rect.top), bottom = Math.min(b.bottom, rect.bottom);
                int dstTop = (top - rect.top) / sample;
                int dstBottom = bottom == rect.bottom ? h : (bottom - rect.top) / sample;
                if (dstBottom <= dstTop) continue;
                Rect src = new Rect(rect.left, top - b.top, rect.right, bottom - b.top);
                Rect dst = new Rect(0, dstTop, w, dstBottom);
                Bitmap part = region(b.png, src, options);
                if (part != null) {
                    canvas.drawBitmap(part, null, dst, null);
                    part.recycle();
                    continue;
                }
                // Old Skia can reject a crop against the last row/column. Only decode
                // the whole strip if it fits comfortably in the per-view memory budget.
                long pixels = (long) intAt(b.png, 16) * (b.bottom - b.top);
                if (pixels * 4 > Runtime.getRuntime().maxMemory() / 8) throw new IOException("Large band");
                part = BitmapFactory.decodeByteArray(b.png, 0, b.png.length);
                if (part == null) throw new IOException("Invalid band");
                try {
                    canvas.drawBitmap(part, src, dst, null);
                } finally { part.recycle(); }
            }
            return output;
        } catch (IOException | InterruptedException | RuntimeException | OutOfMemoryError error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            if (output != null) output.recycle();
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap region(byte[] png, Rect src, BitmapFactory.Options options) throws IOException {
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(png, 0, png.length, false);
        if (decoder == null) return null;
        try { return decoder.decodeRegion(src, options); }
        finally { decoder.recycle(); }
    }
}
