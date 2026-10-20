# Guangzhou subway map

广州地铁线路图 离线查看软件

无申请储存权限，无申请网络权限，无任何权限

当前 `sample` 应用支持 Android 5.0+（API 21）。

[安装包下载](https://github.com/CandyTek/GuangzhouSubwayMap/releases/latest)

`library2` 只保留单张大图浏览组件 `SubsamplingScaleImageView`，支持分块解码、拖动、双指缩放和双击缩放。已移除 ViewPager、Fragment、预览 Activity、下载和 Glide；唯一的 AndroidX 依赖是 `androidx.exifinterface:exifinterface`。

在 Activity 中直接加载 assets 图片：

```kotlin
val imageView = SubsamplingScaleImageView(this)
setContentView(imageView)
imageView.setImage(ImageSource.asset("subway.png"))
```

类位于 `cc.shinichi.library.view.subsampling` 包下。Activity 销毁时调用 `imageView.recycle()` 释放图片资源；缩放位置的保存和恢复示例见 `sample` 中的 `MainActivity2`。旧的 `ImagePreview` 链式 API 已移除。

构建当前应用：`./gradlew :sample:assembleDebug`（JDK 17）。
