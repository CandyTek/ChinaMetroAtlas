package cc.shinichi.bigimageviewpager;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/** Rasterize the first page off the UI thread, with no persistent copy of the PDF. */
final class PdfMap {
    private PdfMap() {}

    private static long pixelBudget(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        long limit = manager != null && manager.isLowRamDevice() ? 4_000_000L : 24_000_000L;
        if (Build.VERSION.SDK_INT >= 26 && manager != null) {
            // Android O moved bitmap pixels to native memory. A small Java heap alone
            // shouldn't turn a vector diagram into an unreadable thumbnail.
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            if (info.lowMemory) limit = Math.min(limit, 2_000_000L);
            // Allow for PDFium, the ARGB bitmap and lossless encoder scratch space.
            long available = Math.max(0, info.availMem - info.threshold);
            long budget = Math.min(limit, Math.max(1_000_000L, available / 32));
            // Stable sizes keep repeat downloads identical as other apps allocate memory.
            for (long tier : new long[]{24, 16, 12, 8, 4, 2, 1}) {
                if (budget >= tier * 1_000_000L) return tier * 1_000_000L;
            }
        }
        Runtime heap = Runtime.getRuntime();
        long free = heap.maxMemory() - (heap.totalMemory() - heap.freeMemory());
        return Math.min(limit, Math.max(1, free / 16));
    }

    // Reject HTML error pages and interrupted transfers before invoking PDFium.
    // Android 5 can crash on the next render after passing a non-PDF to PdfRenderer.
    private static void checkDocument(File pdf) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(pdf, "r")) {
            byte[] header = new byte[5];
            file.readFully(header);
            if (!"%PDF-".equals(new String(header, StandardCharsets.US_ASCII))) {
                throw new IOException("Expected a map PDF");
            }
            byte[] tail = new byte[(int) Math.min(1024, file.length())];
            file.seek(file.length() - tail.length);
            file.readFully(tail);
            if (!new String(tail, StandardCharsets.US_ASCII).contains("%%EOF")) {
                throw new IOException("Incomplete map PDF");
            }
        }
    }

    static Bitmap render(Context context, File pdf) throws IOException {
        checkDocument(pdf);
        long pixels = pixelBudget(context);
        try (ParcelFileDescriptor input = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(input)) {
            if (document.getPageCount() == 0) throw new IOException("Empty map PDF");
            try (PdfRenderer.Page page = document.openPage(0)) {
                try {
                    return draw(page, pixels);
                } catch (OutOfMemoryError tooLarge) {
                    return draw(page, pixels / 4);
                }
            }
        }
    }

    private static Bitmap draw(PdfRenderer.Page page, long pixels) throws IOException {
        CaptureSize size = CaptureSize.calculate(page.getWidth(), page.getHeight(), pixels);
        if (size.width < 800 || size.height < 600) throw new IOException("Map PDF too small");
        Bitmap image = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888);
        try {
            image.eraseColor(Color.WHITE);
            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return image;
        } catch (RuntimeException | OutOfMemoryError failure) {
            image.recycle();
            throw failure;
        }
    }

    @SuppressWarnings("deprecation")
    static boolean encode(Bitmap image, OutputStream output) {
        if (Build.VERSION.SDK_INT >= 30) {
            // For lossless WebP, the numeric setting controls compression effort only.
            return image.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 75, output);
        }
        // Android 10 encodes quality 100 losslessly. Earlier encoders only support lossy WebP.
        return image.compress(Bitmap.CompressFormat.WEBP, Build.VERSION.SDK_INT == 29 ? 100 : 99, output);
    }
}
