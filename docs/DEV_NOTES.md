# JK无水印 · 开发与排障笔记

> 这是从原 README 抽出的详细开发记录（历史版本、接口核对、实测数据、限制）。日常使用请看根目录 README。

---

# JK无水印 · Android v1.0.12

个人专用的抖音 / 小红书无水印视频、图集、实况下载 APP。
Kotlin + Jetpack Compose（Material 3），解析接口契约参考 [jiuhunwl/short_videos](https://github.com/jiuhunwl/short_videos)。

> 仅供个人学习与合法保存使用，请尊重原作者版权，勿用于批量抓取、二次分发或商业用途。

> **GitHub 下载说明**：安装包不放在源码文件里，请在本仓库的 **Releases** 页面下载 `JKNoMark-v1.0.13.apk`。

## v1.0.12 更新（2026-12-26）

- **删除所有“原图 / 原画 / 原片”标签**：视频档位、来源、按钮、提示、预览和设置文案都改成中性表述；旧标签即使出现在数据里也会被界面过滤
- **视频档位按规格排序**：按分辨率（宽 × 高像素面积）从大到小，同分辨率按文件大小从大到小；缺规格的排最后；默认选中排序后的第一档
- **修复 aespa 视频“原画比下面小”**
  - 旧逻辑把 `play?ratio=default` 的 302 当“原画”，但这条实际是 720×1280 / 3,325,518 字节
  - 详情里的 1080×1920 / 3,994,240 字节才是最高档
  - 现在不再特殊置顶默认流，按实际规格排序；默认 302 流按大小/编码匹配到真实档位，不再用顶层 1080×1920 错标
- **抖音详情档位会波动，补上 `play` ratio 探测**：实测 `aid=6383` 有时 11 档、有时只剩 7 档（最高 720p H265），但 `play?ratio=1080p` 仍返回 1080p 3.99 MB；现在会探测 480p/540p/720p/1080p（以及更高源对应的 1440p/2160p），补回详情接口漏掉的档位
- 图集图片仍按作者发布顺序；图片预览的原图分辨率和大小显示保留不变
- versionCode 13 / versionName 1.0.12

### v1.0.11（历史）

- **图片全屏预览显示原图分辨率和大小**
  - 解析结果新增 `imageWidths/imageHeights`：小红书取 `imageList[].width/height`，抖音取 `images[].width/height`
  - 预览页标题下方显示：`2160 × 3840 · 5.4 MB`（以小红书壁纸第一张为例）
  - 分辨率立即显示；文件大小只对当前原图地址异步探测（HEAD，失败用 `Range: bytes=0-0`），不下载整张图
  - 探测中显示“大小获取中…”，成功显示真实大小，失败显示“大小未知”；不阻塞看图与保存原图
  - 结果按原图 URL 缓存（`ImageSizeCache`），滑走再滑回来不重复探测
  - 只显示原图的大小，不显示压缩预览图的大小
- versionCode 12 / versionName 1.0.11

### v1.0.10（历史）

- **修复抖音 4K 图文选了最小 WebP**：抖音详情 `images[].url_list` 通常给 3 个地址（p3 WebP、p9 WebP、p3 JPEG），APP 之前固定取第一个（q75 WebP）；现在按 `~noop` 原图 → PNG → JPEG → WebP 排序
  - 用户提供的《4K凡人壁纸》`v.douyin.com/wWCH_jDxwC0/`：17 张图，`3870×2160`
  - 旧地址取到 WebP **330,386 字节**；详情里的 JPEG **743,271 字节**
  - 无头浏览器抓桌面页找到 `~noop.jpeg`，下载后与详情 JPEG **字节完全相同**（MD5 `6570361613ca5d151da5bfcaaf1e0aa5`，3870×2160）——说明该作品最高可用无水印文件就是 743 KB JPEG，没有更大的未公开原图可拿
- **新增单张图片全屏预览**
  - 点九宫格图片 → 全屏预览；左右滑动切换；顶部显示 `i / N`
  - 底部“保存原图（第 N 张）”按钮才触发下载；左上角关闭
  - 九宫格右下角的小下载图标保留，可直接一键保存原图
  - 预览用压缩图（小红书 720 缩略图 + 1440 全屏预览；抖音用 WebP 预览），保存的仍是原始文件
- versionCode 11 / versionName 1.0.10

### v1.0.9（历史）

- **修复小红书图片被压小**：之前 `fileId` 图片地址拼了 `?imageView2/2/w/0/format/jpg`，CDN 会重新转成小 JPG；现在改用**不带参数的原始 `fileId` 地址**，直接拿原图
  - 用户提供的金玟庭壁纸笔记 `xhslink.com/o/AgB8jvYrKvf`：共 10 张图；第 1 张页面 `2160×3840`，旧地址只给 383 KB JPG，原始地址给 **5,700,331 字节 PNG**
  - 10 张原图实际为 2.16–15.10 MB 的 PNG；旧压缩地址只有 160 KB–1.50 MB
- **按原图真实类型命名**：解析时探测原始图片 `Content-Type`，下载任务自动使用 `.png` / `.jpg` 等正确后缀和 MIME，不再把 PNG 存成 `.jpg`
- **预览与下载分开**：结果页的封面和九宫格缩略图继续用 720 宽压缩预览，点下载才保存原始大图，避免结果页加载几十 MB 原图
- versionCode 10 / versionName 1.0.9

### v1.0.8（历史）

- **删除在线解析**：APP 只保留抖音、小红书的内置解析；移除在线模式、智能模式和“在线解析接口”设置
- **设置页更简单**：去掉解析模式与接口地址模板，只保留保存目录、剪贴板识别、深浅色、关于等设置
- **升级时清理旧设置**：自动删除旧版本保存的 `parse_mode` 与 `endpoint_template`，不再保留任何在线接口配置
- **解析入口直连内置**：`ParseRepository.parse()` 直接调用抖音 / 小红书内置解析器，不再请求第三方解析服务，也不再向任何在线接口发送分享链接
- **再次核对上游**：`short_videos` 最新 `main` 的抖音、小红书解析器和 `sv.php` 仍与 12-25 时一致（文件时间 2026-12-25 04:33），没有新规则需要跟进
- versionCode 9 / versionName 1.0.8

### v1.0.7（历史）

- **按 `short_videos` 当前接口约定重新核对在线解析**：对照上游 `main` 的 `api/douyin/DouyinParser.php`、`api/xiaohongshu/XiaohongshuParser.php`、`api/sv.php` 与统一 JSON 3.0 文档；这些接口文件与 12-25 核对时一致
- **修复在线接口漏读小红书 `video_backup`**：小红书 PHP 实际把 `video_backup` 返回成**单个 URL 字符串**（或 null），而 APP 之前只按 JSON 数组处理，导致这个备用地址被忽略。现在统一兼容：
  - 小红书 PHP：单个字符串 / null
  - 抖音 PHP：字符串数组
  - JSON 3.0 文档 / 演示接口：对象数组（单个对象也兼容）
  - 对象无 `label`/`quality` 时用 `gear_name` 兜底，再没有才显示“备用画质”
- 在线接口仍只按上游约定读取 `code/msg/data` 与 `type/url/quality/size/images/live_photo/video_backup` 等字段，不新增校验、不改写上游返回的 URL
- versionCode 8 / versionName 1.0.7

### v1.0.6（历史）

- **修复小红书部分大视频“下载完又被删”**：Spark《黑天鹅魅魔冬冬！》原片实际 40,007,455 字节，但页面 `mediaV2.video.md5` 与该原片实际 MD5 不一致（实际 `2de4ba2e…`，页面 `76976f64…`；h264/h265 流也对不上）。旧逻辑下载完成后按页面 MD5 判失败并删文件
  - 现在小红书不再把 `mediaV2.video.md5` 作为强制下载校验，仅保留 `Content-Length` 字节数与响应类型校验
  - 这条 Spark 笔记实测可解析出原片 `1088×1934` / 40,007,455 字节，以及 720×1280 H.265 6,504,153 / H.264 9,671,560 等流
- **抖音原画大小探测兜底**：若最终 CDN URL 的 HEAD/Range 都拿不到大小，会改探测 `play` 接口（line 0/1）取总大小，解决偶发原画显示 0 字节
- **回归测试**：androidTest 新增 Spark 原片用例（5 项真机测试）；JVM 16 / 16 通过
- versionCode 7 / versionName 1.0.6

### v1.0.5（历史）

- **视频结果改为“全部片源”列表**：每档显示画质、`宽 × 高`、文件大小、编码、码率、来源；按分辨率和大小由用户自己选，下载只走所选档，不自动换档
- **抖音补齐完整档位**：内置解析现在同时请求 `aid=392139` 与 `aid=6383` 两份详情。实测 `6383` 返回 12 个带真实分辨率/大小的 `bit_rate` 档位（1080p H.264/H.265、多档 720p/540p）；合并 `392139` 的档位、各 `play_addr*` 和原画后，样本共可列出 16 个候选，另含 `720×720` 带水印下载源
- **小红书合并两套流**：同时合并 `video.media.stream` 与 `mediaV2.stream` 的所有编码数组，再按 URL/规格去重，不再“一个为空才用另一个”
- **来源标注**：每档标明 小红书原片 / 小红书流 / 抖音原画 / 抖音详情 / 抖音带水印 / 在线接口；已知带水印的流也列出并标红
- **大小探测兜底**：CDN 的 HEAD 偶发失败或返回 0 时，改用 `Range: bytes=0-0` 的 GET 从 `Content-Range` 取总大小，避免偶发“大小未知”
- **在线模式**仍只列服务端实际返回的 `url` + `video_backup`，并标“在线接口”；在线接口无法凭空列出它没返回的片源
- 本版不新增原片身份判定、历史基准或 MD5 宣传；已有的下载字节数/可用 MD5 校验继续保留
- versionCode 6 / versionName 1.0.5

### v1.0.4（历史）

- **视频画质可选**：解析结果列出每一档的**画质、分辨率、文件大小、编码/码率**，默认选“原画”，由用户明确点选要保存的版本；下载只走所选档位，失败时不会自动换成低清版本
- **下载前原片校验**：
  - 小红书 `mediaV2.video.md5` 与 `originVideoKey` 原片一起提供；实测 winter 的 `114,483,896` 字节原片 MD5 = `15e370b2c3355916df935da31e1c4942`，与页面记录完全一致，下载完成后会再校验 MD5
  - 下载请求使用 `Accept-Encoding: identity`，响应有 `Content-Length` 时核对实际写入字节数；不足/超额/MD5 不符都会判失败并清理临时文件
- **小红书原片路径修正**：内置解析始终优先 `consumer.originVideoKey`；其余 720p 流单独列为可选项，不再作为原片的自动兜底。原片分辨率从 `mediaV2.video.width/height` 读取（winter 为 `4320×7680`）
- **小红书实况视频**：优先查找 `imageList[i]` / `livePhoto` 树中的 `originVideoKey`；没有原始 Key 时选已知无水印标识优先的最高流，并在结果卡明确提示“实况预览流（非原片，可能带水印）”。不再把实况预览流叫原片
- **智能模式改为内置优先**：内置直取原片（小红书 `originVideoKey` / 抖音 `play` 302）成功时不再经过第三方接口；内置失败才尝试在线兜底，并明确标注“画质未校验”。空白/未知画质不再被显示成“原画”
- **核对上游接口后的适配**：`video_backup` 同时兼容 JSON 3.0 的对象数组与旧版字符串数组；在线接口结果中的各档也会出现在画质列表中（标注为接口提供、未校验）
- versionCode 5 / versionName 1.0.4

### v1.0.3（历史）

- **修复小红书视频只拿到 720p**：优先读取 `video.consumer.originVideoKey` 原始文件（`https://sns-video-bd.xhscdn.com/<key>`）；页面的 h264/h265 流降级为备用
- 没有 `originVideoKey` 时，回退流按“分辨率 → 码率”排序，不再无条件优先低码率 h265
- **小红书解析提速**：
  - `/o/` 等分享短链改为移动 UA 优先，1–2 次请求直达移动笔记页，不再先跟随到登录页
  - 智能模式下，默认演示接口（只支持抖音）不再用于小红书，省掉无效请求
  - 自定义在线接口在智能模式下最多等 12 秒，超时即回退内置直连
- 实测用户提供的 winter 视频：界面显示原画 **109.2 MB**（1024 进制），实际下载 **114,483,896 字节**，与笔记记录里 4320×7680 / 9 秒原片一致
- versionCode 4 / versionName 1.0.3

### v1.0.2（历史）

- APP 内左上角 / 设置→关于的图标改回用户提供的**完整原图**（不再裁切兔兔特写），与桌面图标观感一致
- 图片集 / 实况解析结果新增“单张图片”九宫格（每行 3 张缩略图），点任意一张即可**单独下载**；顶部“下载全部原图”仍保留
- 默认保存目录改为 `Download/JK无水印`：
  - Android 10+ 通过 `MediaStore.Downloads`（`RELATIVE_PATH=Download/JK无水印/`）写入；首次下载自动创建目录，无需手动选目录或授权
  - 设置里仍可点“更改”使用 SAF 自定义目录；选过自定义目录后可点“恢复默认目录”
  - v1.0.2 首次启动会把旧的已选目录迁移为默认目录，已有下载历史保留
- 发布 APK 开启 R8 混淆与资源收缩（APK 2.8 MB）；minSdk 调整为 29（Android 10+）
- versionCode 3 / versionName 1.0.2

### v1.0.1（历史）

- 修复小红书新分享短链 `https://xhslink.com/o/…` 无法解析：桌面 UA 被 302 到 `/login?redirectPath=…` 时，从 redirectPath 还原原始笔记 URL、ID 和 xsec_token，再用移动端 UA 读取移动版页面（`noteData.data.noteData`）
- 启动图标换成用户提供的兔兔图（自适应图标）

## 安装

- 安装包：从 [GitHub Releases · v1.0.12](https://github.com/jjken77/JKNoMark/releases/tag/v1.0.12) 下载附件 `JKNoMark-v1.0.12.apk`（2,878,996 字节）；安装包不放在源码文件里
- SHA-256：`bd8e69734c63cc19ea137445638b6de1d3c4ca2e3a1c781b27027590978ad3c3`（与 Release 附件 `JKNoMark-v1.0.12.apk` 一致）
- 系统要求：Android 10+（minSdk 29），compileSdk / targetSdk 37
- 已在 **REDMI K100 Pro Max / Android 17** 真机上安装 v1.0.12（versionCode 13），并完成解析逻辑/全部片源选项/壁纸真机实测（锁屏状态下使用 instrumentation；界面点击流程待解锁后复测）
- 本版 APK 使用本机调试签名，适合个人试用；后续长期使用建议改用固定发布签名
- 首次启动会请求通知权限；下载默认保存到 `Download/JK无水印`，无需手动授权，目录不存在时会自动创建（也可在设置里改自定义目录）

## 已实现功能

- **分享链接解析**：抖音、小红书；支持整段分享文案、短链（含 `xhslink.com/o/...`）、`/video/`、`/explore/`、`/note/`、`/discovery/item/` 链接
- **剪贴板**：回到 APP 时自动识别并填入（可关闭）；也有手动“粘贴剪贴板”按钮
- **结果展示**：封面、标题/描述、作者、时长、文件大小、画质、解析方式、内容类型（视频 / 图集 / 实况）
- **全部片源列表**：视频解析后逐档显示画质名、`宽 × 高`、大小、编码、码率、来源；按分辨率→大小排序，默认第一档；所有档位都可点选；下载按钮同步显示所选档位的名称与大小
- **下载内容**：
  - 视频：抖音合并详情档位与 `play` 各 ratio 探测，按实际分辨率/大小排序；小红书优先 `originVideoKey` 原始文件；只保存用户选中的那一档，失败不自动降级
  - 图集：逐张保存最高可用图片（小红书用原始 `fileId` 地址，按实际 `Content-Type` 保存为 PNG/JPG；抖音优先 `~noop`/PNG/JPEG，最后才 WebP）
  - 图集 / 实况结果里显示单张图片缩略图网格：点图片打开全屏预览（左右滑动、`i / N`、分辨率与大小、底部“保存图片”）；点右下角下载图标可直接保存该张图片
  - 实况：逐张保存图片 + 对应的实况 MP4
  - 直接流式写入平台原始字节，**不做转码、不做二次压缩**；有 `Content-Length` 时校验字节数
- **保存目录**：默认 `Download/JK无水印`（自动创建、无需授权）；可在设置里改为 SAF 自定义目录，并可恢复默认
- **下载体验**：前台服务、进度条/百分比/已下载字节、取消、失败提示、完成/失败/取消通知、点击通知回到 APP
- **重复下载检查**：跳过已有文件，或全部重新下载并自动改名 `(2)`、`(3)`……
- **下载记录**：本地持久化，升级 APP 后保留；可删除单条或清空（不删除已保存文件）
- **设置**：保存目录；剪贴板识别开关；深浅色跟随系统；关于
- **取消清理**：中途取消会删除未完成的临时文件，不留下半截文件
- **解析速度**：小红书短链移动端优先，通常几秒内返回结果

## 截图

> 下列截图来自 v1.0.3；v1.0.4 / v1.0.5 新增的“全部片源”列表尚未重新截图。

![首页、解析结果、下载进度、下载完成四联图](docs/screenshots/overview.png)

| 首页 | 解析结果（小红书 `/o/` 短链） | 单张图片选择 |
| --- | --- | --- |
| ![首页](docs/screenshots/home.png) | ![解析结果](docs/screenshots/parsed.png) | ![单张图片](docs/screenshots/gallery.png) |

| 下载完成 | 设置（默认目录） | 下载记录 |
| --- | --- | --- |
| ![下载完成](docs/screenshots/success.png) | ![设置](docs/screenshots/settings.png) | ![下载记录](docs/screenshots/history.png) |

新启动图标（桌面截图局部）：![新启动图标](docs/screenshots/launcher.png)

## 解析架构

v1.0.8 起 APP 只保留抖音、小红书的内置解析：没有在线 / 智能模式，也没有在线接口设置，不会把分享链接发给第三方解析服务。下载请求直接访问平台 CDN。

### 内置直连

内置解析按 short_videos 的规则用 Kotlin 重写：

- **抖音**：分享短链 → `aweme_id` → `api.amemv.com/aweme/v1/aweme/detail/`（免 Cookie）。视频同时请求 `aid=392139`（主详情/统计）和 `aid=6383`（完整码率列表）；合并两份详情的 `bit_rate/bitRateList`、`play_addr/play_addr_h264/play_addr_265` 和 `download_addr`（标注带水印），按 URL 与规格去重。`aweme.snssdk.com/aweme/v1/play/` 会探测 480p/540p/720p/1080p（以及更高源对应的 1440p/2160p）补回详情接口波动的档位，`ratio=default` 只作为普通档位按实际大小匹配分辨率，不再当“原画”置顶；按分辨率→大小排序。同时处理图集 `images[]`、实况 `images[].video`。
- **小红书**：笔记页 → 解析 `window.__INITIAL_STATE__` → 取视频流 / 图片 / 实况流。
  - state 里会出现 `new Set([])`、`new Map({})`、`undefined` 等 JS 表达式，内置解析会先清洗成严格 JSON。
  - `xhslink.com/o/…` 新短链：桌面 UA 可能被 302 到 `/login?redirectPath=…`；内置解析会从 `redirectPath` 还原原始笔记 URL / ID / xsec_token，再用移动 UA 读取移动页（`noteData.data.noteData`）。
- 短视频始终优先 `video.consumer.originVideoKey`（同时兼容顶层 `originVideoKey`）源文件；分辨率从 `mediaV2.video.width/height` 读取。页面 `mediaV2.video.md5` 不可靠（Spark 实际 `2de4ba2e…`，页面写 `76976f64…`），不再作为强制校验依据；下载只校验 `Content-Length` 与响应类型。
  - 同时合并 `media.stream` 与 `mediaV2.stream` 里的全部编码数组，按 URL 与规格去重；按“已知带水印流置后 → 分辨率 → 码率 → 大小”排序。每个候选都作为独立片源显示。
- 实况图 `stream` 同样逐档带分辨率/码率，并先检查 `imageList[]` / `livePhoto` 子树里是否有 `originVideoKey`；没有 `originVideoKey` 时选最高可用预览流，并在结果卡显示预览流提示。
- 图片优先使用 `fileId` 构造原始地址；**不带任何 `imageView2` 处理参数**，否则 CDN 会把图片压成小 JPG。解析时探测原始 `Content-Type` 决定 `.png` / `.jpg` 后缀，结果页封面/九宫格另用 `?imageView2/2/w/720/format/jpg` 预览。
- 解析结果里的 `engine` 统一显示“内置直连”；不区分模式。

### 与 short_videos 的关系

- `short_videos` 是 PHP 网站项目；本 APP 只在本地参考并移植其抖音/小红书规则，不部署、不调用它的在线接口。
- 2026-12-26 再次核对上游 `main`：抖音、小红书解析器和 `sv.php` 仍与 12-25 一致（文件时间 2026-12-25 04:33），没有新规则需要跟进。
- 上游当前小红书解析仍优先 h265/h264 的 720p 流，`originVideoKey` 只是备用；本 APP 内置优先 `originVideoKey` 并列出全部片源，因此不能直接按上游小红书选流结果来理解本 APP 的内置行为。

### 重要说明

- 解析依赖平台页面和非公开接口，平台随时可能变更或风控；不是永久稳定的官方 API。
- 内置直连随 APK 发布，平台规则变化时需要更新 APP。
- APP 允许明文 HTTP，因为部分小红书 CDN 直链返回 `http://`。
- APP 无统计/埋点；分享链接只发给抖音/小红书，下载请求直接发给平台 CDN。
## 实测记录（2026-12-26，真机 Android 17）

| 项目 | 结果 |
| --- | --- |
| **标签清理与按规格排序（v1.0.12 真机）** | aespa 视频：1080×1920 / 3,994,240 字节排第一；默认 302 流匹配成 720×1280 / 3,325,518 字节排后；老抖音样本、小红书 winter 回归通过；界面无“原画/原图”标签 |
| **JVM 单测（v1.0.12）** | 16 / 16 通过（新增视频档位按分辨率/大小排序与旧原画标签过滤用例） |
| **发布包（v1.0.12）** | 真机 `com.jk.nomark` versionCode=13 / versionName=1.0.12；APK 2,878,996 字节；安装包哈希与 dist 一致 |
| **预览原图信息（v1.0.11 真机）** | 解析结果新增 `imageWidths/imageHeights`：小红书壁纸首图 `2160×3840`、抖音壁纸首图 `3870×2160`；预览大小异步探测（HEAD/Range）并缓存；两个壁纸真机测试通过。因测试机锁屏，预览页文字/探测交互未做界面点击复测 |
| **JVM 单测（v1.0.11）** | 15 / 15 通过 |
| **发布包（v1.0.11）** | 真机 `com.jk.nomark` versionCode=12 / versionName=1.0.11；APK 2,878,996 字节；安装包哈希与 dist 一致 |
| **抖音 4K 壁纸（v1.0.10 真机）** | `douyin.com/note/7682391466891479656`《4K凡人壁纸》：17 张图，`3870×2160`；第一张选到 JPEG **743,271 字节**（旧 WebP 330,386 字节）；DOM `~noop.jpeg` 与详情 JPEG 字节完全相同（MD5 `6570361613ca5d151da5bfcaaf1e0aa5`）；任务 `_01.jpg` / image/jpeg；instrumentation 通过 |
| **图片全屏预览（v1.0.10）** | 新增全屏 Dialog：左右滑动、`i / N`、底部“保存原图（第 N 张）”、左上角关闭；九宫格右下角下载图标保留一键下载；预览使用压缩图，保存原始文件。编译通过；因测试机锁屏，未做界面点击复测 |
| **JVM 单测（v1.0.10）** | 15 / 15 通过 |
| **发布包（v1.0.10）** | 真机 `com.jk.nomark` versionCode=11 / versionName=1.0.10；APK 2,862,612 字节；安装包哈希与 dist 一致 |
| **小红书壁纸原图（v1.0.9 真机）** | `xhslink.com/o/AgB8jvYrKvf`《金玟庭氛围感4K手机壁纸》：10 张图全部为 PNG 原图，单张 2.16–15.10 MB；第 1 张 `2160×3840` 原图 **5,700,331 字节**（旧压缩地址仅 383,040 字节）；下载任务 `_01.png`、MIME `image/png`；结果页缩略图仍用 720 宽压缩预览；instrumentation 通过 |
| **JVM 单测（v1.0.9）** | 15 / 15 通过（新增原图后缀覆盖与任务命名用例） |
| **发布包（v1.0.9）** | 真机 `com.jk.nomark` versionCode=10 / versionName=1.0.9；APK 2,813,452 字节；安装包哈希与 dist 一致 |
| **在线/智能入口删除（v1.0.8）** | 解析模式选择、在线接口模板与在线解析代码已移除；`ParseRepository.parse()` 直接调用抖音/小红书内置解析；旧 `parse_mode`/`endpoint_template` 偏好升级时自动清理；真机 5 项回归通过 |
| **JVM 单测（v1.0.8）** | 14 / 14 通过（移除两条在线接口测试后） |
| **发布包（v1.0.8）** | 真机 `com.jk.nomark` versionCode=9 / versionName=1.0.8；APK 2,813,452 字节；安装包哈希与 dist 一致 |
| **在线接口 `video_backup` 形态回归（v1.0.7 真机）** | 兼容小红书 PHP 单个字符串、抖音 PHP 字符串数组、JSON 3.0 对象数组/单个对象，对象无 label/quality 时回退 gear_name；离线 instrumentation 通过 |
| **JVM 单测（v1.0.7）** | 16 / 16 通过 |
| **发布包（v1.0.7）** | 真机 `com.jk.nomark` versionCode=8 / versionName=1.0.7；APK 2,829,836 字节；安装包哈希与 dist 一致 |
| **Spark 原片下载修复（v1.0.6 真机）** | `xhslink.com/o/4u18VGSCtMh`《Spark-黑天鹅魅魔冬冬！》：`originVideoKey` 实际可下载 40,007,455 字节、`1088×1934`、hvc1、30.6s；原片实际 MD5 `2de4ba2e2389df9eccd3c2038ee20cb5` 与页面 `mediaV2.video.md5` `76976f6422974721ac978d252938bd54` 不一致，h264/h265 流也都不一致。已移除强制 MD5 校验；真机 instrumentation 通过，下载任务不再携带该 MD5 |
| **抖音原画大小兜底（v1.0.6）** | 最终 CDN URL 的 HEAD/Range 都失败时，再探测 `play` 接口 line 0/1；真机抖音回归测试恢复返回原画 `73,591,144` 字节，instrumentation 通过 |
| **JVM 单测（v1.0.6）** | 16 / 16 通过 |
| **发布包（v1.0.6）** | 真机 `com.jk.nomark` versionCode=7 / versionName=1.0.6；APK 2,829,836 字节；安装包哈希与 dist 一致 |
| **抖音全部片源（v1.0.5 真机）** | `7706732036270132480`：合并 `aid=392139` + `6383` 后列出原画 `1080×1440` `73,591,144` 字节、1080p H.264 `16,106,979`、1080p H.265 `3,553,263`、多档 720×960 / 576×768 档位及 720×720 带水印源；选项按 URL 去重；instrumentation 通过 |
| **小红书全部片源（v1.0.5 真机）** | winter：`media.stream` + `mediaV2.stream` 合并后无重复；原画 `4320×7680` `114,483,896` 字节及 720×1280 H.265 `2,470,846` / H.264 等流均作为独立选项列出；instrumentation 通过 |
| **大小探测兜底（v1.0.5）** | HEAD 偶发返回 0 时改用 `Range: bytes=0-0` GET 读取 `Content-Range` 总大小；真机复跑原画大小稳定返回 `73,591,144` |
| **JVM 单测（v1.0.5）** | 16 / 16 通过（新增编码规范化、来源字段保留；原有用例继续通过） |
| **发布包（v1.0.5）** | 真机 `com.jk.nomark` versionCode=6 / versionName=1.0.5；APK 2,829,836 字节；AAPT badging 已核对 |
| **抖音原画与多档（v1.0.4 真机）** | `7706732036270132480`：内置解析首个选项为原画 `1080×1440`、H.264、`73,591,144` 字节；可选列表含 `720×960` H.265 `1,637,795` 字节等详情页档位，原画不带低清自动备份；instrumentation 通过 |
| **小红书原画与多档（v1.0.4 真机）** | winter `xhslink.com/o/1NCmcwVcxYi`：首个选项原画 `4320×7680`、`114,483,896` 字节、MD5 `15e370b2c3355916df935da31e1c4942`；与真机已保存原片的 `md5sum` 完全一致；720p 流作为独立选项列出（如 H.265 `720×1280` `2,470,846` 字节），不再自动兜底；instrumentation 通过 |
| **实况取源逻辑（v1.0.4 真机 fixture）** | 有 `originVideoKey` 的 fixture 选原片；无 Key 且预览流带已知水印标识时选干净流并标为“最高可用画质 / 非原片”；2 项通过（未取得新的真实实况样本做网络回归） |
| **JVM 单测（v1.0.4）** | 15 / 15 通过（新增未知画质/在线接口自称原画不显示为已校验原画、原片禁止低清兜底、水印流排序、所选档携带大小/MD5 且不混入其他档、origin URL 构造） |
| **发布包（v1.0.4）** | 安装到真机 `com.jk.nomark` versionCode=5 / versionName=1.0.4；APK 2,829,836 字节；AAPT badging 已核对 |
| 抖音视频（在线解析） | 人民日报《老君山》· 原画 70.2 MB → 文件 **73,591,144 字节**，与源 Content-Length 一致 |
| 抖音图文（在线解析） | 真实 `/note/` 作品 → 图集 4 张原图，正常保存 |
| 小红书 `/o/` 短链（v1.0.1 修复） | 用户提供的「泡泡分享/存档」→ 图集 **18 张原图**，全部保存成功（118,728–301,312 字节/张）；解析方式“内置直连 · 备用” |
| 图标替换（v1.0.1） | 自适应启动图标 + APP 内 JK 标志均已换成用户提供的兔兔图 |
| 单张图片下载（v1.0.2） | 4 图图集显示 01–04 缩略图；点第 1 张只保存该图（228,799 字节）；再次点击触发重复检查；点“下载全部原图”并“跳过已有”后补齐其余 3 张，最终 4 张成功 |
| 默认目录（v1.0.2） | 下载前 `/sdcard/Download/JK无水印` 不存在；下载单张后目录自动创建，设置页显示“Download/JK无水印 · 默认目录”；MediaStore 写入，无需授权 |
| 图标（v1.0.2） | APP 内标志改为完整原图（不裁切），与桌面图标观感一致；桌面自适应图标保留 |
| R8 发布包（v1.0.2） | 开启混淆与资源收缩后 APK 2.8 MB；安装、启动、解析、单张下载均复测通过 |
| **小红书原画（v1.0.3）** | 用户提供「滴答答滴～～活力金发小狗winter」：`originVideoKey` 原片 → 显示“原画 · 109.2 MB · 0:09”，实际下载文件 **114,483,896 字节**，与源原片 HEAD 的 Content-Length 完全一致（原始 4320×7680） |
| **解析速度（v1.0.3）** | 点解析后首次轮询即出结果（3.2 秒，含 uiautomator dump 自身耗时）；默认演示接口不再参与小红书，短链只走移动端 1–2 跳 |
| 抖音视频（内置模式） | 解析成功，显示“内置直连 · 原画 · 70.2 MB” |
| 小红书视频（v1.0.2 及之前的 720p 流） | 720×1280 → 文件 **6,761,712 字节**，与源 size 一致；v1.0.3 起已改为优先 origin 原片 |
| 小红书图集（内置） | 2 张原图：181,631 / 141,219 字节，命名 `_01.jpg` / `_02.jpg` |
| 小红书实况（内置） | 4 张图 + 1 段实况 MP4，共 5 个文件全部保存成功 |
| 剪贴板自动识别 | 复制链接 → 回桌面 → 再回 APP：自动填入并提示“已从剪贴板识别到小红书链接” |
| 重复下载检查 | 已有文件 → 弹窗；跳过已有 → 提示“文件已存在，无需重复下载”；另存 → 自动生成 `_132480 (2).mp4`，再次实测生成 `(3)` 的下载任务 |
| 取消下载 | 16% · 11.4 MB 时取消 → 提示“未完成的临时文件已删除”，历史记录“已取消”，目录中无 (3) 残留 |
| 完成通知 | 通知栏出现 `下载完成`，点击回到 APP |
| 历史持久化 | 覆盖安装 release 后 4 条历史记录仍在；历史记录页正常展示/删除/清空逻辑 |
| 单元测试（v1.0.3） | 9 / 9 通过（链接提取、state 清洗、登录跳转 URL 还原、接口 URL 拼接、文件名、下载任务生成、默认目录名等）；v1.0.12 为 16 / 16 |

测试文件：默认目录 `Download/JK无水印` 里包含 v1.0.2 的 4 张图（`我有一种疯狂贪恋你早期的病_027a7f_01.jpg` … `_04.jpg`）和 v1.0.3 的 114 MB 原画（`滴答答滴～～活力金发小狗winter_03e8fb.mp4`，114,483,896 字节）；旧版本测试的 18 张图仍在 `Download/1` 目录，不会自动迁移。如需清理可直接删除这些文件。

> 测试单测时发现：当前工程所在路径含中文，Gradle 的单元测试 worker 在 Windows 上会把 classpath argfile 里的中文路径编坏，导致 `ClassNotFoundException`。把同一份源码复制到纯 ASCII 路径（如 `C:\jk_nomark_asciitest`）后 16/16 通过。APK 构建、安装、真机运行不受影响。

## 工程结构

```text
.
├─ app/src/main/java/com/jk/nomark/
│  ├─ MainActivity.kt / JkApp.kt
│  ├─ data/
│  │  ├─ Models.kt / JsonExt.kt / LinkParser.kt / Http.kt
│  │  ├─ DouyinParser.kt / XhsParser.kt          # 内置直连
│  │  ├─ ParseRepository.kt                      # 内置解析入口（抖音 / 小红书）
│  │  ├─ AppPrefs.kt                            # 设置/历史（SharedPreferences）
│  │  ├─ DownloadStorage.kt                     # 默认 Download/JK无水印 / SAF 目录
│  │  ├─ DownloadService.kt / DownloadBus.kt     # 前台下载与进度
│  ├─ ui/
│  │  ├─ AppViewModel.kt / JKRoot.kt
│  │  ├─ HomeScreen.kt / HistoryScreen.kt / SettingsScreen.kt
│  │  └─ Theme.kt
│  └─ res/                                      # 图标、主题资源
├─ app/src/test/.../ParsingRulesTest.kt         # 16 条 JVM 单测
├─ app/src/androidTest/.../OriginalVideoDeviceTest.kt  # 8 条真机 instrumentation
├─ docs/screenshots/
├─ gradle/ + gradlew(.bat)                      # Gradle 9.1.0 wrapper
├─ RELEASE_NOTES.md                             # Release 说明
└─ README.md
```

主要依赖：AGP 9.0.1、Kotlin 2.3.20、Compose BOM 2026.03.01（Material3 1.4.0）、OkHttp 4.12.0、Coil 2.7.0、androidx.documentfile 1.1.0；androidTest 增加 androidx.test.ext:junit 1.3.0 / runner 1.7.0（不进入 release APK）；零后端依赖。

## 重新构建

```powershell
$env:JAVA_HOME = 'C:\App\Android\Studio\jbr'   # JDK 17+ 均可
$env:ANDROID_HOME = 'C:\App\Android\Sdk'      # 需要 Platform 37 与 Build-Tools
cd 'C:\path\to\project'
.\gradlew.bat assembleRelease
# 输出：app\build\outputs\apk\release\app-release.apk
```

说明：工程位于中文目录，`gradle.properties` 里加了 `android.overridePathCheck=true`（AGP 提示为实验选项，但本机构建成功）。如在纯 ASCII 路径构建更稳妥；单测建议在 ASCII 路径副本里跑。

## 已知限制与下一步

1. **原片/校验边界**：APP 能保证下载时不做转码/压缩、按字节直存；下载校验只核对响应类型与 `Content-Length`，不再使用页面 `mediaV2.video.md5` 强制校验（Spark 样本实测该字段不等于原片 MD5）。抖音 `ratio=default` 是平台提供的最高原画档（页面未给出可校验的 MD5），不能证明等同于作者手机里的未压缩母版；没有 `originVideoKey` 的小红书笔记和实况预览流同样无法保证原片，此时会明确标“最高可用画质 / 实况预览流”。
2. **在线/网站部署已移除**：v1.0.8 起 APP 只有内置解析；没有在线模式、在线接口设置或自动部署配置。`short_videos` 只作为规则参考，不再参与运行时。
3. 当前 `short_videos` 上游小红书解析仍优先 720p h265，这与本 APP 内置无关（内置已改为原片优先并列出全部片源）。以后若要参考上游新规则，需要人工对照后更新 APP。
4. 暂不支持断点续传；下载所选档位失败时不会自动换到其他档（可以重新解析后再选）；同一时间只有一个下载任务。
5. 没有单独下载封面 / 背景音乐 / 合成 Live Photo 的选项（图集/实况的单张图片下载已在 v1.0.2 支持；实况按图片 + MP4 分文件保存）。
6. 抖音内置直连的图文/实况仅按上游规则移植，真机验证的是抖音视频（内置）、小红书视频/图集/实况历史记录；抖音内置图文/实况本轮未用新样本复测。
7. 未实现 APP 自更新、解析服务健康检查面板、主页批量解析、登录/Cookie 配置等。
8. 下载服务是前台服务，不是 WorkManager；系统杀进程或强制停止 APP 会中断下载（再次点击可以从头重新下载，已有同名文件走重复检查）。
9. v1.0.4–v1.0.11 新增的**全部片源列表点击、图片全屏预览/原图信息/保存、按所选档下载的完整 UI 流程**因测试机当前停在锁屏，未做界面点击复测；解析出的档位/URL/大小/宽高、原图/预览地址已通过真机 instrumentation 验证，下载校验逻辑已构建并做 JVM 逻辑测试。解锁后应再用真机点选一次“原画”和一次“720p”、并打开一次图片预览确认界面与落盘文件。
