package cc.shinichi.bigimageviewpager;

final class CaptureSize {
    final int width;
    final int height;

    private CaptureSize(int width, int height) { this.width = width; this.height = height; }

    static CaptureSize calculate(double width, double height, long pixelBudget) {
        if (Double.isInfinite(width) || Double.isInfinite(height) || Double.isNaN(width) || Double.isNaN(height)
                || width <= 0 || height <= 0 || pixelBudget <= 0) {
            throw new IllegalArgumentException("Invalid map dimensions");
        }
        double scale = Math.min(4, Math.sqrt(pixelBudget / (width * height)));
        scale = Math.min(scale, 8192 / Math.max(width, height));
        return new CaptureSize(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)));
    }
}
