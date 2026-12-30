# 地图规则维护与发布

[返回项目首页](../README.md) · [打开配置文件](../sample/src/main/assets/map-strategies.json) · [打开 GitHub Actions](https://github.com/CandyTek/ChinaMetroAtlas/actions/workflows/map-strategies.yml)

## 第一次上线

1. 将本次 Android 改动、配置文件、`.github/workflows/map-strategies.yml`、`tools`、`.gitmodules` 和子模块指针一并提交到 GitHub 仓库的 `main` 分支。确认 Actions 已启用，允许工作流写入仓库内容。受保护分支如不允许机器人推送，可通过常规 PR 修改配置。
2. 确认 [公开的规则地址](https://raw.githubusercontent.com/CandyTek/ChinaMetroAtlas/main/sample/src/main/assets/map-strategies.json) 返回 JSON。在手机上打开 **设置 → 地图获取规则 → 立即检查**，看到具体的最近检查时间即表示检查成功。
3. 让旧版用户安装一次带有规则同步功能的版本。后续网址、选择器、提示、已有获取方式的切换和新增城市均可单独发布。引入全新的解析算法或渲染引擎仍需发布新版应用。

默认仓库在 [App.java](../sample/src/main/java/cc/shinichi/bigimageviewpager/App.java) 的 `REPO` 常量中。使用自己的 fork 时，请在编译前把它改成自己的 `所有者/仓库名`，并确认主分支为 `main`。规则与 APK 检查共用该仓库。

## 在 GitHub 修改单个城市

打开 **Actions → 更新地图获取规则 → Run workflow**，选择 `main`。第一次建议保持发布选项未勾选，运行后查看“应用所选城市的改动”中的差异和校验结果。预览不写入仓库。需要上线时再用相同参数运行，勾选 **验证通过后写入 main 并发布规则**。

| 场景 | 操作 |
| --- | --- |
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
  "sourceUrl": "https://metro.example.org/network.png",
  "mode": "direct"
}
```

相同方式下只合并有变动的字段，传 `null` 可删除可选字段。切换方式时只保留城市标识、名称、页面和主页地址，需补全新方式的必填字段。脚本自动递增规则版本，实际发布只提交 JSON。没有变化、城市标识错误、规则不合法或校验失败都会停止发布。

**恢复上一个版本** 时，把旧字段填回去再发布一次，生成更高的版本号。直接回退版本号会被已经收到新规则的手机忽略。工作流验证字段和脚本行为，无法保证目标网站当天一定能打开，发布后还应在手机上点一次 **立即检查** 和该城市的 **更新地图**。

## 配置约定

整个文件使用 UTF-8，大小不超过 128 KiB。顶层仅有 `schema`、`version` 和 `cities`。当前 `schema` 为 1，`version` 为递增正整数，独立于 APK 版本。最多 100 个城市，必须包含广州。旧城市的 `id` 不能删除或更改，否则已有地图将无法按原标识找到。

每个城市必填 `id`、`label`、`sourceUrl`、`mode`。可选 `homeUrl` 控制手动浏览时“官网”按钮的目标。地址应指向官网或其图片站点，优先 HTTPS。标识由小写英文字母开头，长度最多 32，可含小写字母、数字和下划线。选择器使用 CSS 语法。客户端只接受已知字段和内置的处理方式。

| `mode` | 字段与处理顺序 |
| --- | --- |
| `page` | `link` 指定下载链接，`selector` 指定图片，至少填一个。优先下载链接，再看图片的外层原图链接、懒加载地址与实际地址。可用 `section` 限定区域，配合 `heading`、逗号分隔的 `keywords` 筛选标题 |
| `api` | `endpoint` 为 HTTPS 元数据地址，`recordsKey`、`contentKey`、`imageKey` 分别指定记录数组、正文和后备图片字段。接口应将最新文章放在第一条。西安还配置了 `renderer: network`，支持官方线路坐标数据 |
| `embedded` | `frame` 指定嵌入页，至少再填一个 `property`、`selector`、`link` 或 `exportButton`。可读取页面组件中的下载地址，或使用官网自带的 PNG 导出按钮 |
| `article` | `articles` 选择文章链接，按其父元素内日期选择最新条目，`selector` 选择正文图片。可配置 `link` |
| `render` | 必填 `selector` 和 `renderer`，可选 `frame`。杭州用 `svg` 和 `svg.subway-content`，郑州用 `routes` 和 `div#station-ele`，宁波用 `parent` 和 `div.mian.por` 保留父元素背景。普通网页元素可用 `dom` |
| `direct` | `sourceUrl` 直接指向图片，无需额外字段 |
| `manual` | 可用 `hint` 给出长按保存的提示，可用 `selector` 把官网图片滚动到可见区域，由用户确认保存 |

网页提取、渲染和导出使用 APK 内的脚本。GitHub 只提供数据。渲染通常最多 1200 万像素，低内存设备最多 300 万像素，最长边 8192。原图下载不受这个渲染像素上限限制。

## 手机怎样同步

首次打开读取 APK 内置规则和手机上已验证的新版规则。开启自动更新后，启动时会检查是否到期，Android 还会在有网络时调度每日后台任务。成功后 24 小时内跳过自动检查，失败后自动重试间隔至少一小时。实际执行时间受省电策略影响。手动检查不受这些间隔或开关限制。

优先请求 GitHub Raw，网络请求失败时尝试 GitHub Contents API。新版本通过检查后原子写入应用私有空间，下载中的任务继续使用开始时的规则。离线、超时、配置损坏、旧版本或城市不完整时保留可用配置。规则更新不会主动下载或替换离线地图。

## 发布 APK

正式版使用 `com.xiaoming.gzmetro` 和原应用的签名证书。每次发布递增 `versionCode`，让标签与 `versionName` 一致。例如本次版本为 `1.6`、版本号为 `6`，可使用标签 `v1.6`，将签名后的 APK 作为 `sample-release.apk` 上传到 GitHub Release。上传前核对应用 ID、签名、版本和文件名。调试包使用不同包名，仅用于测试。

RC Updater 采用 `lite` 单版本和 `universal` 架构，按发布资源的文件名、大小和 SHA-256 选包。若启用备用清单，需在最新正式版附件中额外提供符合 [RC Updater 说明](../github-rc-updater-android/README_zh.md) 的 `updates.json`。它与地图规则是两个不同的文件。

## 复现设备验证

项目根目录运行以下 PowerShell 命令，将 `$device` 换成专用测试设备的序列号。先打开调试版并下载待测地图。

```powershell
.\gradlew.bat :sample:assembleDebug :sample:assembleDebugAndroidTest
adb -s $device install -r sample/build/outputs/apk/debug/sample-debug.apk
adb -s $device install -r sample/build/outputs/apk/androidTest/debug/sample-debug-androidTest.apk
$runner = 'com.xiaoming.gzmetro.debug.test/androidx.test.runner.AndroidJUnitRunner'
adb -s $device shell am instrument -w $runner
$bench = 'cc.shinichi.bigimageviewpager.ZoomBenchmark'
adb -s $device shell am instrument -w -e class $bench $runner
adb -s $device shell am instrument -w -e levels true -e class $bench $runner
adb -s $device logcat -d -s MetroBench:I
```

测速从全图开始，轮流选择中心和偏离中心的位置，记录动画开始到目标倍率下所有可见图块就绪的耗时。每次包含 280 毫秒动画。首次生成图块与缓存就绪后的表现需要分开比较。没有已下载地图时会跳过测速。

### 1.6 版测试记录

在同一台 Android 13 测试设备上，使用 1080 × 1920 竖屏和相同的地图文件，每张图从全图放到最大 6 次。表中采用 6 次里最慢的一次。新版已生成本地图块缓存。

| 地图 | 原图尺寸 | 改动前 | 1.6 版 |
| --- | --- | --- | --- |
| 广州 JPEG | 8726 × 8721 | 1596 毫秒 | 315 毫秒 |
| 成都 PNG | 16468 × 11867 | 6377 毫秒 | 316 毫秒 |

这些数据包含缩放动画，不包括下载或首次生成缓存的时间。首次下载、清空缓存或设备存储不足时，查看器可能需要直接从原图解码。切换城市后，上一张图仍在进行的解码会在后台结束。

网页渲染集成验证需要专门的调试 WebView。只在可替换的测试页面上运行，脚本会重写当前页面。将对应的 DevTools socket 转发到 `localhost:9224` 后，使用 Node.js 22 以上版本运行 `node sample/src/test/js/render-map.browser-test.js`，可用 `METRO_CDP_URL` 指定调试地址。测试覆盖 SVG 编号位置、站点与线路对齐、屏幕外区域、低内存限制、嵌入页导出 PNG 和父元素背景。
