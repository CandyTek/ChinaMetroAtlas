# 中国城市地铁线路图

地铁线路图离线查看软件，支持广州、深圳、北京、成都、重庆、武汉、杭州、西安、郑州、天津、宁波、合肥、上海、南京、苏州、长沙。

> 收录大于 250km 地铁总里程的城市，青岛地铁官网暂时不可访问。

无需存储权限。更新地图需要网络权限，地图保存在本地，可离线查看。

支持 Android 5.0+（API 21）。

[安装包下载](https://github.com/CandyTek/ChinaMetroAtlas/releases/latest)

`library2` 只保留单张大图浏览组件 `SubsamplingScaleImageView`，支持分块解码、拖动、双指缩放和双击缩放。已移除 ViewPager、Fragment、预览 Activity、下载和 Glide；Gradle 仅额外依赖 AndroidX 注解、ExifInterface。

构建当前应用：`./gradlew :sample:assembleDebug`（JDK 17）。

顶部按钮和长按菜单均可切换城市；记住上次选择。每个城市的地图分别保存于内部目录 `files/maps/<city-id>.img`，更新或切换城市不会覆盖其他城市。缺少当前城市地图时，必须更新、切换城市或退出。

更新策略由 `City.java` 配置，页面提取逻辑位于 `sample/src/main/assets/find-map.js`：

| 策略 | 城市 |
| --- | --- |
| 查找网页中的原图或下载链接 | 广州、深圳、北京、成都、重庆（仅主线路图，忽略海报） |
| 查询官方最新地图元数据，优先下载正文中的 HTTPS 原图 | 西安（避免等待整站应用加载及失效的旧图片路径） |
| 查找嵌入页中的官方地图下载地址 | 武汉 |
| 按发布日期打开最新文章，再提取原图 | 天津 |
| 渲染 SVG/DOM 为 PNG 大图 | 杭州 `svg.subway-content`、郑州 `div#station-ele`、宁波 `div.mian.por`（包含父元素背景） |
| 直接下载指定图片 | 上海、南京、苏州、长沙 |
| 提示用户在官网找到图片后长按保存 | 合肥 |

所有城市均提供官网按钮、可编辑地址栏和长按图片保存；自动更新失败后可自行浏览 HTTP/HTTPS 网站并将图片保存为当前城市地图。“保存页面”优先渲染配置中的地图元素，未配置时选择 SVG、画布或整页。仅接受 HTTP/HTTPS 下载，不提供本地文件访问或 JavaScript 原生接口；跨域重定向不携带原站 Cookie。下载最大 64 MiB，验证图片后才原子替换旧地图。

杭州使用 JavaScript 将 SVG 转为 PNG，保留原始坐标和变换，避免线路编号偏移；郑州使用官网路线数据重绘完整线路，再与站点文字及换乘图标合成，包含屏幕外和负坐标区域。DOM 合成使用随应用打包的 html2canvas 1.4.1（MIT，见 `sample/src/main/assets/vendor/html2canvas-LICENSE.txt`），无需临时访问 CDN。其他页面保留 WebView 文档绘制。

渲染按可用内存限制输出像素数量（通常最多 1200 万像素，低内存设备最多 300 万，最长边 8192）。JavaScript 生成的 PNG 分块传到私有临时文件，验证后原子替换当前城市地图，不在 Java 层再分配整张位图。网站结构或站点的 JavaScript/WebView 兼容性变化时，可使用手动保存或调整提取规则。

关闭更新页时，清理 WebView 的内存和磁盘网页缓存、浏览历史、Cookie、网站存储、表单数据及 HTTP 认证记录，并销毁 WebView。已下载的地图保留在应用私有目录中。

验证：`./gradlew :sample:testDebugUnitTest :sample:assembleRelease`；

JS 提取逻辑：`node sample/src/test/js/find-map.test.js`。

渲染集成验证：在专用测试 WebView 中，将其 DevTools socket 转发至 `localhost:9224` 后，运行 `node sample/src/test/js/render-map.browser-test.js`（Node.js 22+，可用 `METRO_CDP_URL` 指定调试地址）。该测试会替换测试页面，检查 SVG 编号位置、郑州线路与站点对齐、屏幕外完整性及低内存像素限制。


| | |
|--|-|
| ![01.webp](doc/01.webp) | ![02.webp](doc/02.webp) | 
