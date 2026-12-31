package cc.shinichi.bigimageviewpager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * In-memory row offsets for large, single-scan baseline JPEGs (ITU T.81, Annex F).
 * To start Skia at a later MCU row, only the first DC difference of each component
 * needs a new predictor. Copy every other coefficient verbatim. No pixel re-encoding.
 * Unsupported JPEG variants use normal BitmapRegionDecoder on the original file.
 */
final class JpegBands {
    private static final int STRIDE = 192;
    private final byte[] data;
    private final ArrayList<Row> rows = new ArrayList<>();
    private int heightOffset, scan, end, bit;

    private static final class Row {
        final int y, start;
        // Original bit ranges and their replacement for the first DC of each component.
        final int[] from, to, code, length;
        Row(int y, int start, int count) {
            this.y = y;
            this.start = start;
            from = new int[count];
            to = new int[count];
            code = new int[count];
            length = new int[count];
        }
    }

    private static final class Table {
        final short[] codes = new short[65536];
        final int[] dc = new int[12];
    }

    private static final class Component {
        int id, blocks, last;
        Table dc, ac;
    }

    private JpegBands(byte[] data) { this.data = data; }

    static JpegBands index(File file, int width, int height, long limit, MapStorage.Cancellation stop)
            throws IOException {
        long size = file.length();
        if (size < 32 || size > limit) return null;
        byte[] data = new byte[(int) size];
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) { in.readFully(data); }
        JpegBands bands = new JpegBands(data);
        try {
            return bands.parse(width, height, stop) ? bands : null;
        } catch (IndexOutOfBoundsException | IllegalArgumentException unsupported) {
            return null;
        }
    }

    private int u8(int p) { return data[p] & 255; }
    private int u16(int p) { return u8(p) << 8 | u8(p + 1); }

    private boolean parse(int width, int height, MapStorage.Cancellation stop) {
        if (u16(0) != 0xffd8) return false;
        Table[] tables = new Table[20];
        Component[] components = null;
        int maxH = 1, maxV = 1;
        for (int p = 2; p + 4 < data.length;) {
            int marker = u16(p), len = u16(p + 2);
            p += 4;
            int next = p + len - 2;
            if (len < 2 || next > data.length) return false;
            if (marker == 0xffc0) {
                if (components != null || u8(p) != 8 || u16(p + 1) != height || u16(p + 3) != width) return false;
                heightOffset = p + 1;
                int count = u8(p + 5);
                if (count < 1 || count > 4 || len != 8 + count * 3) return false;
                components = new Component[count];
                int blocks = 0;
                for (int i = 0; i < count; i++) {
                    int hv = u8(p + 7 + i * 3), h = hv >> 4, v = hv & 15;
                    if (h < 1 || h > 4 || v < 1 || v > 4 || (count == 1 && hv != 17)) return false;
                    maxH = Math.max(maxH, h);
                    maxV = Math.max(maxV, v);
                    Component c = components[i] = new Component();
                    c.id = u8(p + 6 + i * 3);
                    c.blocks = h * v;
                    blocks += c.blocks;
                }
                if (blocks > 10) return false;
            } else if (marker == 0xffc4) {
                while (p < next) {
                    int id = u8(p++);
                    if (id >= tables.length || (id & 15) > 3 || tables[id] != null) return false;
                    Table t = tables[id] = new Table();
                    int symbol = p + 16;
                    for (int lenBits = 1, code = 0; lenBits <= 16; lenBits++, code <<= 1) {
                        int count = u8(p++);
                        int span = 1 << (16 - lenBits);
                        for (int i = 0; i < count; i++, code++) {
                            int value = u8(symbol++);
                            if (id < 4) {
                                if (value > 11) return false;
                                t.dc[value] = code << 5 | lenBits;
                            }
                            Arrays.fill(t.codes, code * span, (code + 1) * span, (short) (value << 5 | lenBits));
                        }
                    }
                    p = symbol;
                }
                if (p != next) return false;
            } else if (marker == 0xffda) {
                if (components == null || u8(p) != components.length || len != 6 + components.length * 2
                        || u8(next - 3) != 0 || u16(next - 2) != 0x3f00) return false;
                for (int i = 0; i < components.length; i++) {
                    Component c = components[i];
                    if (u8(p + 1 + 2 * i) != c.id) return false;
                    int ids = u8(p + 2 + 2 * i);
                    if ((ids & 0xcc) != 0) return false;
                    c.dc = tables[ids >> 4];
                    c.ac = tables[16 + (ids & 15)];
                    if (c.dc == null || c.ac == null) return false;
                }
                scan = next;
                break;
            } else if (marker != 0xffdb && marker != 0xfffe && (marker < 0xffe0 || marker > 0xffef)) {
                return false; // Progressive, restart markers and multiple scans take the native path.
            }
            p = next;
        }
        if (scan == 0 || components == null) return false;
        // Undo byte stuffing once, in the private buffer. Keep two bytes of lookahead.
        int write = scan;
        for (int i = scan; i < data.length; i++) {
            if (u8(i) == 255) {
                if (u8(i + 1) == 0xd9) { end = write * 8; break; }
                if (u8(i + 1) != 0) return false;
                i++;
                data[write++] = -1;
            } else data[write++] = data[i];
        }
        if (end == 0) return false;
        bit = scan * 8;
        for (int y = 0; y < height; y += 8 * maxV) {
            if (stop.isCancelled()) return false;
            Row row = y % STRIDE == 0 ? new Row(y, bit, components.length) : null;
            for (int x = 0; x < width; x += 8 * maxH) {
                for (int i = 0; i < components.length; i++) {
                    Component c = components[i];
                    for (int block = 0; block < c.blocks; block++) {
                        int at = bit;
                        int n = symbol(c.dc);
                        if (n != 0) {
                            int value = peek() >>> (16 - n);
                            c.last += value < (1 << (n - 1)) ? value + 1 - (1 << n) : value;
                            bit += n;
                        }
                        if (row != null && x == 0 && block == 0) {
                            int size = 32 - Integer.numberOfLeadingZeros(Math.abs(c.last));
                            if (size > 11 || c.dc.dc[size] == 0) row = null;
                            else {
                                int prefix = c.dc.dc[size];
                                row.from[i] = at;
                                row.to[i] = bit;
                                row.code[i] = ((prefix >>> 5) << size)
                                        | (c.last < 0 ? c.last - 1 + (1 << size) : c.last);
                                row.length[i] = (prefix & 31) + size;
                            }
                        }
                        for (int k = 1; k < 64;) {
                            int ac = symbol(c.ac);
                            if (ac == 0) break;
                            int count = ac & 15;
                            k += 1 + (ac >>> 4);
                            if (count > 10 || k > 64 || (count == 0 && ac != 0xf0)) return false;
                            bit += count;
                        }
                    }
                }
            }
            if (row != null) rows.add(row);
        }
        if (bit > end || end - bit > 7 || rows.isEmpty() || rows.get(0).y != 0) return false;
        rows.add(new Row(height, bit, 0));
        return rows.size() > 2;
    }

    private int peek() {
        int p = bit >>> 3;
        return ((u16(p) << 8 | u8(p + 2)) >>> (8 - (bit & 7))) & 65535;
    }

    private int symbol(Table table) {
        int value = table.codes[peek()];
        if (value == 0) throw new IllegalArgumentException();
        bit += value & 31;
        return value >>> 5;
    }

    @SuppressWarnings("deprecation")
    Bitmap read(Rect rect, int sample) {
        // Leave a little neighbouring data for chroma interpolation at strip boundaries.
        int first = 0, last = rows.size() - 1;
        while (first + 1 < last && rows.get(first + 1).y <= rect.top - 16) first++;
        while (last > first + 1 && rows.get(last - 1).y >= rect.bottom + 16) last--;
        Row row = rows.get(first), bottom = rows.get(last);
        int height = bottom.y - row.y;
        // Reserve a little room for byte stuffing. Rare slices with more 0xff
        // bytes than the budget permits can still be read by the native decoder.
        int length = (bottom.start - row.start + 7) / 8;
        int budget = (int) Math.min(8L << 20, Runtime.getRuntime().maxMemory() / 32);
        if (scan + length + 64 > budget) return null;
        Sink slice = new Sink(Math.min(budget, scan + length + length / 16 + 256));
        System.arraycopy(data, 0, slice.data, 0, scan);
        slice.used = scan;
        slice.data[heightOffset] = (byte) (height >>> 8);
        slice.data[heightOffset + 1] = (byte) height;
        int at = row.start;
        for (int i = 0; i < row.from.length; i++) {
            if (!slice.copy(data, at, row.from[i])) return null;
            slice.put(row.code[i], row.length[i]);
            at = row.to[i];
        }
        if (!slice.copy(data, at, bottom.start)) return null;
        int padding = (8 - slice.bits) & 7;
        slice.put((1 << padding) - 1, padding);
        slice.data[slice.used++] = -1;
        slice.data[slice.used++] = (byte) 0xd9;
        try {
            BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(slice.data, 0, slice.used, false);
            if (decoder == null) return null;
            try {
                Rect src = new Rect(rect);
                src.offset(0, -row.y);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sample;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                return decoder.decodeRegion(src, options);
            } finally { decoder.recycle(); }
        } catch (IOException unsupported) { return null; }
    }

    private static final class Sink {
        final byte[] data;
        int used, bits;
        long pending;

        Sink(int size) { data = new byte[size]; }

        void put(int value, int length) {
            pending = (pending << length) | value;
            bits += length;
            while (bits >= 8) {
                bits -= 8;
                byte b = (byte) (pending >>> bits);
                data[used++] = b;
                if (b == -1) data[used++] = 0;
            }
        }

        boolean copy(byte[] src, int from, int to) {
            while (from < to) {
                // Room for a stuffed byte, the next DC code or final padding and EOI.
                if (used > data.length - 12) return false;
                int i = from >>> 3;
                int n = Math.min(8 - (from & 7), to - from);
                put((src[i] >>> (8 - (from & 7) - n)) & ((1 << n) - 1), n);
                from += n;
            }
            return used <= data.length - 10;
        }
    }
}
