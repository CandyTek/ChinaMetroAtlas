package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptureSizeTest {
    @Test public void keepsLargeMapsInsideMemoryAndDimensionLimits() {
        for (double[] dimensions : new double[][]{{1700,1270}, {7000,6996}, {100000,10000}, {1024,900}}) {
            for (long budget : new long[]{3_000_000L, 12_000_000L}) {
                CaptureSize size = CaptureSize.calculate(dimensions[0], dimensions[1], budget);
                assertTrue((long) size.width * size.height <= budget);
                assertTrue(size.width <= 8192 && size.height <= 8192);
                assertEquals(dimensions[0] / dimensions[1], (double) size.width / size.height, 0.02);
            }
        }
    }
    @Test public void rejectsUnavailableLayouts() {
        for (double invalid : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            try { CaptureSize.calculate(invalid, 1000, 3_000_000); fail(); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
