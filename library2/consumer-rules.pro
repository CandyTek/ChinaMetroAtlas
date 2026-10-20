# CompatDecoderFactory creates decoders reflectively, including custom decoders.
-keepclassmembers class * implements cc.shinichi.library.view.subsampling.decoder.ImageDecoder {
    public <init>();
    public <init>(android.graphics.Bitmap$Config);
}
-keepclassmembers class * implements cc.shinichi.library.view.subsampling.decoder.ImageRegionDecoder {
    public <init>();
    public <init>(android.graphics.Bitmap$Config);
}
