# 地图规则维护与发布

[返回项目首页](../README.md) · [使用指南](guide.md) · [打开配置文件](../sample/src/main/assets/map-strategies-v2.json) · [打开 GitHub Actions](https://github.com/CandyTek/ChinaMetroAtlas/actions/workflows/map-strategies.yml)

## 规则兼容性

从 1.7 起使用[第二版规则](../sample/src/main/assets/map-strategies-v2.json)。1.6 只能解析[第一版规则](../sample/src/main/assets/map-strategies.json)，继续在原地址读取。第二版增加里程、PDF、网页渲染方式和备用图，旧版应用需要先升级一次才能使用。APK 内只打包对应的规则文件。

升级时保留各城市已下载的地图和自动同步开关，删除旧的规则缓存，重新计算检查时间。已发布的 1.6 不会因为第二版规则上线而收到无法解析的字段。

## 第一次上线

1. 将本次 Android 改动、配置文件、`.github/workflows/map-strategies.yml`、`tools`、`.gitmodules` 和子模块指针一并提交到 GitHub 仓库的 `main` 分支。确认 Actions 已启用，允许工作流写入仓库内容。受保护分支如不允许机器人推送，可通过常规 PR 修改配置。
2. 确认 [公开的规则地址](https://raw.githubusercontent.com/CandyTek/ChinaMetroAtlas/main/sample/src/main/assets/map-strategies-v2.json) 返回 JSON。在手机上打开 **设置 → 地图获取规则 → 立即检查**，看到具体的最近检查时间即表示检查成功。
3. 让旧版用户安装一次带有规则同步功能的版本。后续网址、选择器、提示、已有获取方式的切换和新增城市均可单独发布。引入全新的解析算法或渲染引擎仍需发布新版应用。

默认仓库在 [App.java](../sample/src/main/java/cc/shinichi/bigimageviewpager/App.java) 的 `REPO` 常量中。使用自己的 fork 时，请在编译前把它改成自己的 `所有者/仓库名`，并确认主分支为 `main`。规则与 APK 检查共用该仓库。

## 在 GitHub 修改单个城市

打开 **Actions → 更新地图获取规则 → Run workflow**，选择 `main`。第一次建议保持发布选项未勾选，运行后查看“应用所选城市的改动”中的差异和校验结果。预览不写入仓库。需要上线时再用相同参数运行，勾选 **验证通过后写入 main 并发布规则**。

| 场景 | 操作 |
| --- | --- |
| 修改地铁里程 | 选择城市，在里程栏填整数公里数。工作流和客户端按里程降序排列，同里程保持 JSON 中的顺序 |
| 上海换了图片地址 | 选择上海，获取方式保持不变，在网址栏粘贴新原图地址 |
| 重庆换了网页结构 | 选择重庆，在 CSS 选择器栏填写新的主线路图选择器，避免匹配海报 |
| 网页改为直接提供图片 | 选对应城市，将获取方式改为“图片直链”，填写完整原图地址 |
| 站点临时只支持手动保存 | 选择“官网手动保存”，填写官网地址，在其他字段中填 `{"hint":"找到线路图，长按图片保存。"}` |
| 需要变更多个字段 | 在其他字段填 JSON 对象。一个字段不要在表单与 JSON 中填写不同的值 |
| 新增城市 | 选择“其他或新增城市”，填写完整城市对象。今后也可用这个入口按 `id` 修改。常用城市可再添加到工作流的下拉列表 |

下例展示切换到 SVG 渲染所需的字段。示例域名仅用于说明，发布前应换成实际官网并确认页面可访问。

```json
{
  "mode": "render",
  "sourceUrl": "https://metro.example.org/network",
  "selector": "svg.subway-content",
  "renderer": "svg"
}
```

新增一个城市的示例

```json
{
  "id": "newcity",
  "label": "新城",
  "mileageKm": 204,
  "sourceUrl": "https://metro.example.org/network.png",
  "mode": "direct"
}
```

相同方式下只合并有变动的字段，传 `null` 可删除可选字段。切换方式时只保留城市标识、名称、里程、页面和主页地址，需补全新方式的必填字段。脚本自动递增规则版本，实际发布只提交 JSON。没有变化、城市标识错误、规则不合法或校验失败都会停止发布。

**恢复上一个版本** 时，把旧字段填回去再发布一次，生成更高的版本号。直接回退版本号会被已经收到新规则的手机忽略。工作流验证字段和脚本行为，无法保证目标网站当天一定能打开，发布后还应在手机上点一次 **立即检查** 和该城市的 **更新地图**。

## 配置约定

整个文件使用 UTF-8，大小不超过 128 KiB。顶层仅有 `schema`、`version` 和 `cities`。当前 `schema` 为 2，`version` 为递增正整数，独立于 APK 版本。最多 100 个城市，必须包含广州。旧城市的 `id` 不能删除或更改，否则已有地图将无法按原标识找到。

每个城市必填 `id`、`label`、`mileageKm`、`sourceUrl`、`mode`。`mileageKm` 为 1 到 100000 的整数。选择城市时按此字段从大到小排列，里程相同的城市沿用原顺序。可选 `homeUrl` 控制手动浏览时“官网”按钮的目标。地址应指向官网或其图片站点，优先 HTTPS。标识由小写英文字母开头，长度最多 32，可含小写字母、数字和下划线。选择器使用 CSS 语法。客户端只接受已知字段和内置的处理方式。

| `mode` | 字段与处理顺序 |
| --- | --- |
| `page` | `link` 指定下载链接，`selector` 指定图片，至少填一个。优先下载链接，再看图片的外层原图链接、懒加载地址与实际地址。可用 `section` 限定区域，配合 `heading`、逗号分隔的 `keywords` 筛选标题。设置 `imageSource` 为 `first` 可直接取第一张匹配图，为 `network` 则按线网标识和尺寸筛选 |
| `api` | `endpoint` 为 HTTPS 元数据地址，`recordsKey`、`contentKey`、`imageKey` 分别指定记录数组、正文和后备图片字段。接口应将最新文章放在第一条。西安还配置了 `renderer: network`，支持官方线路坐标数据 |
| `embedded` | 用 `frame` 指定嵌入页，再填 `property`、`selector`、`link` 或 `exportButton`。如当前页已有 PNG 下载按钮，可只填 `exportButton`，还可用 `readySelector` 等待地图内容出现 |
| `article` | `articles` 选择文章链接，可用逗号分隔的 `keywords` 筛选标题，按附近日期取最新文章。用 `selector` 选择正文图片。可配 `link` 或 `imageSource` |
| `render` | 必填 `selector` 和 `renderer`。可配 `frame` 进入嵌入页，`readySelector` 等待地图内的指定子元素。成对配置 `menuSelector` 和 `menuText` 可以点击指定名称的网页菜单 |
| `direct` | `sourceUrl` 指向图片。若配置同站点 `homeUrl` 和 `selector`，直链失败后从该页的第一张匹配图片重新获取一次 |
| `pdf` | `sourceUrl` 必须为 HTTPS。原生渲染 PDF 第一页，背景为白色，保存为 WebP，随后清理临时文件 |
| `manual` | 可用 `hint` 给出长按保存的提示，可用 `selector` 把官网图片滚动到可见区域，由用户确认保存 |

### 页面处理细节

- 长沙在运营图区域读取 `.xwyyt img`。济南只读运营服务中标题含“线路图”或“线网图”的最新文章，用 `.headingNews .show_text img` 取第一张。两者都设置 `"imageSource": "first"`，忽略外层链接和后续时刻表，自动提取时不让 WebView 重复加载大图。
- 青岛优先使用官网大图直链，失效时在官网首页匹配 `#viewer > img`。第二次也失败时保留旧地图。
- 杭州和大连使用 `svg`。大连从 `iframe#ditie` 进入 `svg#zoomable`，连同指南针、图例等外部图片一起导出。郑州用 `routes` 和 `div#station-ele`，宁波用 `parent` 和 `div.mian.por` 保留父元素背景。普通网页元素可用 `dom`。
- 沈阳用 `canvas`。在官网点击“行程查询”，进入查询页后，按网页重绘的范围缩放，包含屏幕外的站点。福州用 `labels`，配置 `labels` 选择站名，把隐藏的桌面版底图、图标和多行文字一起导出。
- 长春从官网首页“运营线路”区域匹配 `.n-route .nr-pic > img.img`，也可按该区域内的 `alt="运营线路"` 识别原图，排除放大插件的 `.zoomImg` 副本和新闻配图。使用 `"imageSource": "first"`，直接读取图片地址，文件名变化后仍能取到新图。自动获取时 WebView 不加载首页图片。
- `backup` 可提供一个带 `provider` 名称的 HTTPS 备用来源，沿用主城市的标识、名称和里程，禁止嵌套。主站加载 6 秒或获取失败时显示备用按钮，只有用户点选才打开备用站。长春的备用图由[高德地图页面](https://amap-pc-ssr.amap.com/ssr/subway/changchun-2201)的下载按钮生成，保留来源标识。删除备用入口可在更新表单中填写 `{"backup":null}`。

网页提取、渲染和导出使用 APK 内的脚本。GitHub 只提供数据。网页渲染通常最多 1200 万像素，低内存设备最多 300 万像素。PDF 上限为 2400 万像素，低内存设备最多 400 万像素，再按可用内存调整。两类渲染的最长边均不超过 8192 像素。原图下载和网页自带的 PNG 导出不受此渲染上限限制。

[Android 8.0 起位图像素使用原生内存](https://developer.android.com/topic/performance/graphics/manage-memory)，PDF 依据系统可用内存和低内存阈值分档，更早的系统使用 Java 堆预算。[WebP 编码](https://developer.android.com/reference/android/graphics/Bitmap.CompressFormat)在 Android 11 及以上使用无损模式，Android 10 使用质量参数 100 的无损模式，低版本使用质量参数 99。

## 手机怎样同步

首次打开读取 APK 内置规则和手机上已验证的新版规则。开启自动更新后，启动时会检查是否到期，Android 还会在有网络时调度每日后台任务。成功后 24 小时内跳过自动检查，失败后自动重试间隔至少一小时。实际执行时间受省电策略影响。手动检查不受这些间隔或开关限制。

优先请求 GitHub Raw，网络请求失败时尝试 GitHub Contents API。新版本通过检查后原子写入应用私有空间，下载中的任务继续使用开始时的规则。离线、超时、配置损坏、旧版本或城市不完整时保留可用配置。规则更新不会主动下载或替换离线地图。

## 构建与验证

使用 JDK 17 或 21、Android SDK 35 和仓库自带的 Gradle Wrapper。首次克隆需要拉取 RC Updater 子模块。Windows 可把下面命令中的 `./gradlew` 换为 `.\gradlew.bat`。

```sh
git submodule update --init --recursive
./gradlew :sample:assembleDebug :sample:assembleRelease
./gradlew :sample:testDebugUnitTest :updater:testDebugUnitTest :sample:lintDebug
node sample/src/test/js/find-map.test.js
node --test tools/update-strategy.test.js
```

- `:sample` 是当前应用。调试包在 `sample/build/outputs/apk/debug/sample-debug.apk`，包名带 `.debug`，可与正式版共存。正式版包名为 `com.xiaoming.gzmetro`。发布前请用原证书[在命令行签名](#发布-apk)。
- `:library2` 提供大图浏览器。缩放时预加载目标区域，在内存中复用附近的图块。大图刚打开时，部分细节需要等后台解码完成。
- `:updater` 来自独立子模块 [RC Updater Android](https://github.com/CandyTek/github-rc-updater-android)，随包提供 Apache 2.0 许可和 NOTICE。[html2canvas](../sample/src/main/assets/vendor/html2canvas-LICENSE.txt) 用于合成网页地图。[PNGJ](../sample/src/androidTest/assets/vendor/pngj-NOTICE.txt) 仅用于生成测试图片。
- 自动提取与手动浏览仅使用 HTTP(S)，不开放本地文件访问或 JavaScript 原生接口。跨域重定向不携带原站 Cookie。

## 发布 APK

正式版使用 `com.xiaoming.gzmetro` 和原应用的签名证书。每次发布递增 `versionCode`，让标签与 `versionName` 一致。1.8 的版本号为 `8`，对应标签 `1.8`。调试包使用不同包名，仅用于测试。

在项目根目录用 PowerShell 构建。将 `$keyStore` 和 `$previousApk` 指向本地签名文件和上一版正式 APK，按提示输入密码。密钥库包含多把密钥时，用 `-KeyAlias` 指定别名。

```powershell
.\gradlew.bat :sample:assembleRelease
.\tools\sign-release.ps1 -KeyStore $keyStore -PreviousApk $previousApk
```

[签名脚本](../tools/sign-release.ps1) 默认使用 Android SDK Build Tools 35.0.0，先对齐再签名，校验签名、对齐和上一版证书后输出 `build/dist/v1.8/sample-release.apk`。其他版本使用对应版本号的目录。上传 GitHub Release 前核对应用 ID、版本和文件名。不要将密钥库或密码提交到仓库。

RC Updater 采用 `lite` 单版本和 `universal` 架构，按发布资源的文件名、大小和 SHA-256 选包。若启用备用清单，需在最新正式版附件中额外提供符合 [RC Updater 说明](https://github.com/CandyTek/github-rc-updater-android/blob/main/README_zh.md) 的 `updates.json`。它与地图规则是两个不同的文件。

## 复现设备验证

项目根目录运行以下 PowerShell 命令，将 `$device` 换成专用测试设备的序列号。先打开调试版并下载待测地图。

```powershell
.\gradlew.bat :sample:assembleDebug :sample:assembleDebugAndroidTest
adb -s $device install -r sample/build/outputs/apk/debug/sample-debug.apk
adb -s $device install -r sample/build/outputs/apk/androidTest/debug/sample-debug-androidTest.apk
$runner = 'com.xiaoming.gzmetro.debug.test/androidx.test.runner.AndroidJUnitRunner'
adb -s $device shell am instrument -w $runner
# 可选联网测试，用官网 HTML 模拟已失效的青岛图片地址，再从首页提取原图
adb -s $device shell am instrument -w -e liveQingdao true -e class 'cc.shinichi.bigimageviewpager.BrowserSessionTest#failedDirectImageFallsBackToOfficialPage' $runner
# 已下载广州、上海、成都三张地图时，额外逐像素对比原图与内存分区解码结果
adb -s $device shell am instrument -w -e compare guangzhou:shanghai:chengdu -e class cc.shinichi.bigimageviewpager.MapBandsTest $runner
# 长春官网的渐进式 JPEG 走原图解码。仅对小于 1200 万像素的图片逐块对比查看器和整图解码结果
adb -s $device shell am instrument -w -e compareOriginal changchun -e class cc.shinichi.bigimageviewpager.ViewerTest $runner
$bench = 'cc.shinichi.bigimageviewpager.ZoomBenchmark'
adb -s $device shell am instrument -w -e class $bench $runner
adb -s $device shell am instrument -w -e levels true -e class $bench $runner
adb -s $device logcat -d -s MetroBench:I
```

测速从全图开始，轮流选择中心和偏离中心的位置，记录动画开始到目标倍率下所有可见图块就绪的耗时。每次包含 280 毫秒动画。使用 `-e levels true` 可测连续放大的各个倍率。全图首次显示时间单独记录为 `overview`。没有已下载地图时会跳过测速。

### 1.8 覆盖升级验证

在 Android 5.0.2 和 Android 15 模拟器上安装正式版 1.7，下载上海线路图，再用同一证书签名的 1.8 覆盖安装。两台设备的首次安装时间均未改变，重启应用后直接显示原有的上海线路图。

### 23 城版的设备验证

在 Android 5.0.2 和 Android 13 上，从正式签名的 1.6 覆盖安装 1.7，原有上海地图均可离线打开。取消删除后保留地图，确认后移除对应绿点，其他城市不受影响。Android 13 测试机只保存青岛地图时，删除前后应用私有目录的 `du` 读数从 1869 KiB 降至 33 KiB。

在 Android 13 测试机上，青岛直链和首页提取均得到 6804 × 4044 的图片。长沙、济南、青岛原图与官网文件的 SHA-256 分别一致。香港 PDF 输出 5968 × 4021 的无损 WebP，约 1.59 MiB。香港从全图放到最大 6 次，可见区域全部清晰耗时 312 到 334 毫秒，含 280 毫秒动画。

同一次验证中，大连、沈阳和福州的 PNG 分别为 3782 × 3172、3645 × 3291 和 4028 × 2956。长春官网当时连接超时，手动选择高德备用图得到 5842 × 5371 的 PNG。上述八张地图共占 17460 KiB，应用私有目录为 17500 KiB，含调试测试的偏好文件。数字使用下文的 `du` 命令统计，具体占用随网站和设备变化。

单独验证长春时，在 Android 13 测试机上先下载高德备用图，再用缓存的官网首页和原图重放更新流程。应用只请求了一次线路图。官网缓存图的扩展名是 `.png`，实际为 3303 × 3256 的渐进式 JPEG。保存文件与缓存原图的 SHA-256 一致，查看器的 25 个图块与整图解码结果逐像素一致。更新后只保留一份长春地图，WebView 配置目录已清理。模拟原图返回 HTTP 404 时，旧图保留，仍可选择高德。

### 1.6 升级到存储优化版的历史验证

每座城市保留一份原文件。下载页使用独立的 `:map` 进程，只在访问网页时初始化 WebView。下载进程持有文件锁期间，主进程不会清理它正在使用的文件。关闭下载页后，主进程等文件锁释放再清理网页资料和未完成的下载。启动时会补做清理，并移除 1.6 版的 `cache/map-tiles-v1`。用户设置、已验证的规则和离线地图都保留。

查看器按需在内存中为大图建立索引，切换地图时释放。可支持的单扫描基线 JPEG 使用原始压缩系数，非交错 PNG 在不依赖上一行的地方切分。索引数据预算取 24 MiB 和应用最大堆内存的 1/12 中较小的值，不含屏幕上正在显示的位图。若格式不支持、内存不足或索引尚未就绪，查看器可以直接从原图解码。

在同一台 Android 13 测试机上，用 1.6 调试包下载广州线路图，待图块生成完毕后记录占用。随后用 [68e6ae1](https://github.com/CandyTek/ChinaMetroAtlas/commit/68e6ae1c7b97975d0c0db4aea943ed066b4e22ec) 的调试包覆盖安装，再次更新同一张图并返回主屏幕。全程无需手动清理应用数据。系统设置中“存储和缓存”的读数如下。原图为 10,420,604 字节，升级和重复下载前后的文件编号、SHA-256 都相同。

| 系统显示项 | 1.6 | 存储优化版 |
| --- | ---: | ---: |
| 应用大小 | 438 kB | 331 kB |
| 用户数据 | 14.97 MB | 10.44 MB |
| 缓存 | 17.15 MB | 0 B |
| 总计 | 32.56 MB | 10.77 MB |

系统会按需重建图形缓存，实际读数可能变化。要核对各目录，可在关闭下载页几秒后运行以下命令。调试包可用 `run-as`，正式包不可用。为避免测试数据影响测量，请在运行仪器测试之前读数。

```powershell
adb -s $device shell run-as com.xiaoming.gzmetro.debug du -ak .
adb -s $device shell "run-as com.xiaoming.gzmetro.debug sh -c 'sha256sum files/maps/*.img'"
```

广州、上海和成都三张图合计 23,902,221 字节，三张图的 SHA-256 都与 1.6 下载的原图相同。上面 `du` 命令报告的应用私有数据目录从 68,739 KiB 降至 23,404 KiB，减少约 66%。该命令统计文件系统已分配的空间，不包含 APK，和系统设置的总计口径不同。

同一设备上，按上面的测速命令从全图放到最大 6 次。广州和成都的全图首次显示分别耗时 466 和 1,654 毫秒，6 次放大中最慢的一次分别为 320 和 316 毫秒，包含动画。测试使用 1080 × 1920 竖屏，速度随图片、设备和后台负载变化。

### 1.6 版历史测速

在同一台 Android 13 测试设备上，使用 1080 × 1920 竖屏和相同的地图文件，每张图从全图放到最大 6 次。表中采用 6 次里最慢的一次。1.6 版已生成本地图块缓存。

| 地图 | 原图尺寸 | 改动前 | 1.6 版 |
| --- | --- | --- | --- |
| 广州 JPEG | 8726 × 8721 | 1596 毫秒 | 315 毫秒 |
| 成都 PNG | 16468 × 11867 | 6377 毫秒 | 316 毫秒 |

这些数据包含缩放动画，不包括下载或首次生成缓存的时间。首次下载、清空缓存或设备存储不足时，查看器可能需要直接从原图解码。切换城市后，上一张图仍在进行的解码会在后台结束。

网页渲染集成验证需要专门的调试 WebView。只在可替换的测试页面上运行，脚本会重写当前页面。将对应的 DevTools socket 转发到 `localhost:9224` 后，使用 Node.js 22 以上版本运行 `node sample/src/test/js/render-map.browser-test.js`，可用 `METRO_CDP_URL` 指定调试地址。测试覆盖 SVG 编号与外部图例、画布重绘、竖排站名、站点与线路对齐、屏幕外区域、低内存限制、嵌入页导出 PNG 和父元素背景。
