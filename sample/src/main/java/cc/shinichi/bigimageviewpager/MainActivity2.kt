package cc.shinichi.bigimageviewpager

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import cc.shinichi.library.view.subsampling.ImageSource
import cc.shinichi.library.view.subsampling.ImageViewState
import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView

class MainActivity2 : Activity() {
    private lateinit var imageView: SubsamplingScaleImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        imageView = SubsamplingScaleImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            setMaxScale(5f)
        }
        setContentView(imageView)
        @Suppress("DEPRECATION")
        val imageState = savedInstanceState?.getSerializable(IMAGE_STATE) as? ImageViewState
        imageView.setImage(ImageSource.asset("subway.png"), imageState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        imageView.state?.let { outState.putSerializable(IMAGE_STATE, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        imageView.recycle()
        super.onDestroy()
    }

    companion object {
        private const val IMAGE_STATE = "image_state"
    }
}
