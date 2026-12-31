# 中国城市地铁线路图

在 Android 手机上下载各城市的地铁线路图，没网时也能查站名和换乘。支持 Android 5.0 及以上系统。地图保存在应用私有目录，无需存储权限。

[下载正式版](https://github.com/CandyTek/ChinaMetroAtlas/releases/latest) · [维护地图获取规则](doc/strategies.md)

| 选择城市 | 放大查看 | 设置 |
| --- | --- | --- |
| ![选择城市并下载线路图](doc/01.webp) | ![放大查看广州地铁站名](doc/02.webp) | ![分别管理规则更新与应用更新](doc/03.webp) |

## 使用方法

1. 首次打开，选择城市，点 **下载线路图**。合肥会进入官网，长按图后选 **保存为合肥地图**。
2. 在地图上双击放大或还原，双指缩放，单指拖动。底部可缩小、查看全图、放大或进入全屏。轻点地图可隐藏或显示工具栏。
3. 点左上角城市名换城市。绿点表示已经下载，重新打开应用时会回到上次的城市。
4. 点 **更新地图** 获取该城市的新图。自动下载失败时可以重试，或去官网长按图片保存。动态图可以尝试 **保存页面**。取消或失败都会保留已有地图。

## 三种更新分别做什么

| 入口 | 作用 | 默认行为 |
| --- | --- | --- |
| 地图页的 **更新地图** | 下载当前城市的线路图 | 用户手动发起 |
| 设置里的 **地图获取规则** | 同步城市列表、网址、选择器和获取方式 | 开启后台更新，可点 **立即检查** |
| 设置里的 **应用更新** | 从 GitHub Releases 检查 APK 新版本 | 启动检查默认关闭，可选每天或每周，安装需要用户确认 |

地图网站改版后，维护者可以在 [GitHub Actions](https://github.com/CandyTek/ChinaMetroAtlas/actions/workflows/map-strategies.yml) 选择城市并发布新规则。已支持规则同步的客户端会在下次检查时采用新规则。已有离线地图保持原样。

## 支持的城市

| 获取方式 | 城市与处理细节 |
| --- | --- |
| 从网页提取原图或下载地址 | 广州、深圳、北京、成都、重庆。重庆只取主线路图，跳过海报 |
| 读取官方地图元数据 | 西安优先使用正文中的 HTTPS 原图。接口仅提供线路坐标时，在本地绘制线网图 |
| 查找嵌入页中的下载地址或导出按钮 | 武汉 |
| 按发布日期打开最新文章，提取原图 | 天津 |
| 渲染 SVG 或页面元素 | 杭州保留 SVG 的标注位置，郑州合成完整线路和站点，宁波包含父元素背景 |
| 直接下载图片 | 上海、南京、苏州、长沙 |
| 官网长按保存 | 合肥，入口在运营服务的轨道网络图 |

## 构建与验证

使用 JDK 17 或 21、Android SDK 35 和仓库自带的 Gradle Wrapper。首次克隆需要拉取 RC Updater 子模块。Windows 可把下面命令中的 `./gradlew` 换为 `.\gradlew.bat`。

```sh
git submodule update --init --recursive
./gradlew :sample:assembleDebug :sample:assembleRelease
./gradlew :sample:testDebugUnitTest :updater:testDebugUnitTest :sample:lintDebug
node sample/src/test/js/find-map.test.js
node --test tools/update-strategy.test.js
```

- `:sample` 是当前应用。调试包在 `sample/build/outputs/apk/debug/sample-debug.apk`，包名带 `.debug`，可与正式版共存。正式版包名为 `com.xiaoming.gzmetro`。发布前请使用原签名证书签署正式包。
- `:library2` 提供大图浏览器。缩放时预加载目标区域，在内存中复用附近的图块。大图刚打开时，部分细节需要等后台解码完成。
- `:updater` 来自独立子模块 [RC Updater Android](https://github.com/CandyTek/github-rc-updater-android)，随包提供 Apache 2.0 许可和 NOTICE。[html2canvas](sample/src/main/assets/vendor/html2canvas-LICENSE.txt) 用于合成网页地图。[PNGJ](sample/src/androidTest/assets/vendor/pngj-NOTICE.txt) 仅用于生成测试图片。
- 自动提取与手动浏览仅使用 HTTP(S)，不开放本地文件访问或 JavaScript 原生接口。跨域重定向不携带原站 Cookie。

## 离线地图占用多少空间

以下说明对应主分支。每座城市只保存一张 `files/maps/<id>.img`。官网下载的图片按原文件保存，网页渲染的地图保存为无损 PNG。单次下载上限为 64 MiB，更新时会暂存新图，验证通过后再替换旧图。内容相同时保留原文件和当前缩放位置。清除应用数据或卸载会删除离线地图。

打开离线地图时无需启动 WebView。缩放用的索引和图块只放在内存里。退出下载页后，应用自动清理网页数据和未完成的下载。若应用被强行停止，下次启动会补做清理，也会移除旧版的磁盘图块缓存。Android 在使用期间仍可能产生少量临时缓存。

[规则字段、发布步骤和设备验证](doc/strategies.md)
