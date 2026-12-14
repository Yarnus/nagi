# 界面验收

按 [设计规范](README.md) 和 [页面说明](screens.md) 检查受影响页面。
使用脱敏数据，至少覆盖浅色 / 深色、320dp 窄屏、1.5x / 2x 字号和宽屏布局。
以下是验收要求，不是已通过清单。

## 通用检查

- [ ] 长昵称、长标题、空元数据不会截断关键信息、重叠或崩溃。
- [ ] 文字与图标对比度符合用途；半透明控件按实际背景检查。
- [ ] 独立控件热区至少 48dp，无障碍名称、角色、选中及禁用状态正确。
- [ ] 系统栏、输入法和浮动控件不遮挡操作或列表末项；大字号下控件可增高。
- [ ] 磨砂静态回退可用，动画关闭时交互正常；隐藏控件不拦截触控或保留动作语义；顶栏与底栏渐进过渡区无重影，悬浮控件淡阴影不被外层 `48dp` 热区容器裁切。
- [ ] 弹窗、轻量悬浮面板、下拉菜单与浮动提示复用共享 `NagiDialog` / `NagiConfirmDialog` / `NagiFrostedSheet` / `ForumScopePickerSheet` / `FrostedDropdownMenu` 容器（`menu` 材质、发丝描边、顶部内高光、淡悬浮阴影、透明列表行或内嵌详情区与胶囊按钮），未使用未统一样式的原生 Material `AlertDialog`。
- [ ] 胶囊在高饱和彩色底色合成后的主要文字对比度在浅色、深色与回退态均达到 `>= 4.5:1`，且快速滑动帧时间不劣于基线。
- [ ] 加载、空、错误、刷新、追加状态可区分，刷新和失败保留已读内容。
- [ ] 列表独立虚拟化、键稳定；窗口变化和返回导航保持阅读位置。

## 功能回归

| 范围 | 重点场景 |
| --- | --- |
| 滚动分页 | 所有分页列表（版块主题、搜索话题、私信收件箱与会话、用户主题 / 回复）；接近末尾追加、同页合并、去重、明确重试、已知末页停止、未知边界如实显示；不依赖底部分页按钮 |
| 账号隔离 | 登录、退出、切换时不显示旧计数 / 内容，迟到结果不能恢复旧账号状态 |
| 导航 | 同组版块原地切换；账号页面连续返回不弹空主页，转场期间有效操作不丢失；主题入口快速连点后一次返回来源，返回后可立即重开，不同主题仍可逐层返回 |
| 子板块设置 | 导航与过滤 ID 分离；错误属性不可写；串行提交、成功后重读第一页、保存与读取失败分开；结果不明跨版块切换仍锁定 |
| 主题列表元数据 | 作者昵称与时间保留；窄屏和大字号下无残留图标占位、对齐与换行正常 |
| 主题已读与新回复 | 未读/有新回复主题保持主文字色，已读且无更新标题用次级文字色（双栏当前选中项保持主色）；回复数胶囊展示 `+N`（>99 为 `+99+`，无障碍读取准确增量；未知回复基线仅在有更新活跃时间时显示金色小圆点）并暴露 `已读`/`有新回复` 无障碍状态；只看作者筛选不覆盖回复基线；账号/游客隔离，Room 7→8 迁移保留历史与进度并支持清空未收藏进度联动重置 |
| 主题排序与精华区 | `最新发布` / `最近活跃` / `精华区` 切换回顶与精华分页；第 1 页确认无精华时展示空状态与 `切回最新发布` 并在本版隐藏入口，网络/权限错误不隐藏，切换版块或账号后恢复 |
| 阅读器 | 楼层元数据缺失、客户端回退、跳页 / 跳楼、只看楼主及只看该层主；主楼分享卡片（顶栏与主楼入口、非首页按需加载、浅色 / 深色 / 暖纸切换、默认含贴条/热评/前排回复与本地二维码、静态折叠/附件标签、超长截断、隐藏私人标记、JPEG 导出分享）；主题分享 / 复制链接 / 浏览器打开；楼层复制内容 / 链接；回复胶囊显隐不跳动，末层可完整滚到控件上方 |
| 热点回复 | 仅第 1 页主楼展示；窄屏单列、宽屏双列、2x 字号不裁切；预览跳过引用块；`lou` 为 0 不显示 `#0`，点击按 `pid` 定位到同页或跨页原楼层，公开作者行独立跳转资料 |
| 图片浏览 | 正文图片按内容宽度自适应等比展示不裁切左右边缘、长图高度上限与 `长图` 标记、占位不跳动；多图左右滑动画廊与页码、放大态阻止翻页冲突；长图 / 横图适应窗口与全屏 `适宽` 快捷放大、双指中心缩放、1–5 倍限制、拖动边界、双击与还原、关闭重开；保存相册与分享图片（含回退地址）；失败重试；横竖屏与窗口变化、深色 / 大字号、系统栏避让与 TalkBack 操作 |
| 深层链接 | 可信 NGA 源站帖子（含页码 / 楼层定位）、版块 / 合集、公开 UID 冷热启动导航；伪装域名、含凭据 URL 与操作参数链接不截获；剪贴板分享文本与 URI 提取、居中磨砂打开 / 忽略弹窗（等宽按钮与窄屏大字号纵排）、冷启动与后台切回触发、空读不污染时间戳及本机复制 / 同时间戳防重复提示 |
| 正文链接 | 普通 / 旧式 BBCode 与 tid 引用去标签；可信主题站内打开并返回原位置；公开 UID 进入资料页；行内 pid 链接保留定位参数、用户名正确编码；外链和带定位参数链接沿用外部打开；伪装域名、凭据 URL、危险协议和匿名 UID 不作为站内导航；代码块保持原文 |
| 引用卡片 | 摘要不展开祖先引用或加载图片；有片段时延迟读取完整原帖，无片段时加载；失败保留片段且显式重试；无目标不定位；同主题 / 跨主题定位、退出只看楼主及返回来源位置；追加 / 前插期间定位后分页不锁死、迟到成功或失败不污染状态；账号切换隔离；连续回复头不崩溃、非法显式主题不回退、过期页码不放大总页数、未知分页不猜测 |
| 正文排版 | h 标题语义；颜色在浅深内容底色上的对比度；相对字号、窄屏大字号换行、对齐、嵌套 / 编号列表、分隔线和 stripbr；`style` / `fixsize` 安全子集（浅深主题及作者背景下的文字对比度、字号叠加夹紧、无定位与 `dybg` 请求）；多层数字实体的 emoji / 空格及链接末尾编码空格；解码所得标签不重新解释，代码原文不变；无效样式安全降级，未知标签保持可读 |
| 富文本表格与媒体 | td 变体、`colspan` / `rowspan` 合并单元格（含越界截断）、百分比列宽夹紧与无重叠边框、嵌套表格、单元格内链接 / 表情 / 图片 / 代码 / 折叠；横向滚动；noimg 日期路径、album 换行分隔、直链视频站内播放（`*.gif.mp4` 首帧缩略、全屏播放/暂停/进度拖动/有音轨静音切换/保存/分享/外部打开兜底）与音频/附件入口及安全 URL；骰子确定性、上下文缺失与无效表达式 |
| 评分 | 赞踩取消与互切；无回执不猜分；进度不改变楼层高度；失败保留状态，未知结果仅由对应楼层重读解锁；并发刷新不重复累计 |
| 编辑 | 含表情及折叠标签的长回复在共用回复浮窗内编辑，无标题栏位，输入法打开时可继续输入、预览和保存；原始 BBCode、所有权、准备失败、草稿隔离；接受后只刷新当前页一次，拒绝保留输入，未知结果关闭重开仍不重发 |
| 私信 | 预填未修改直接退出；有改动才确认；资料来源编辑器不请求收件箱，退出回原标签与位置；收件箱 / 会话列表自动分页，私信正文图片点击打开 `ImageViewer` |
| 图片上传 | 系统选择 / 取消、支持格式与 10MB 限制、选区插入、多图及删除标签、上传中不可提交 / 关闭、明确拒绝可重试、结果不明不重放；账号切换丢弃迟到结果、发帖草稿恢复附件校验 |
| 表情 | 行内换行、原色与深色底衬、稳定占位、复制原始代码；内联面板不遮挡输入框、最近使用账号隔离、编辑态代码高亮与发帖/评论/回复预览、键盘切换与返回收起、正反选区、输入法组合文本、连续插入、引用前缀及只读状态 |
| 排版与匿名发布 | 删除线 `[del]`、24 色 `[color]` 面板包裹与预览对比度；匿名开关在发帖 / 回复 / 引用 / 评论可用且在编辑 / 私信隐藏 |
| 通知 | 0 / 1 / 99 / 100+ / 未知计数；本机计数与已读状态一致，不常驻展示实现机制说明；刷新及空响应不丢历史、重复更新摘要但不重置已读、打开单条 / 全部已读、超出上限自动修剪、重启留存；无触发人通知（如赞/踩）不展示假发信人且区分类型；点击带楼层通知准确跳至目标页与楼层；无效目标不可导航 |
| 资料 | 匿名 / 缺失字段、签名展开、独立标签缓存、重建从第一页读取、自身 / 游客私信入口；头像菜单快捷入口打开当前账号对应标签，返回来源页，访客隐藏；窄屏大字号仍可滚动到设置 |
| 用户标记 | 资料页新增 / 修改 / 删除、24 字符及控制字符校验、匿名无入口；UID 关联、账号 / 游客隔离、Room 4→5 保留原数据、重启留存；中英文标记与昵称 / 楼主标签居中对齐，窄屏大字号不重叠，帖子及两种评论视图同步更新 |
| GitHub 反馈 | 入口外部打开正确仓库的模板选择页；仅预填版本、Android 与设备信息，特殊字符编码正确；无浏览器时可复制链接或关闭重试；GitHub 登录前后、模板选择后的字段保留与必填校验需网页验收，不实际提交 Issue |
| 版本检查与发布页 | 启动静默请求 `releases/latest` 重定向、不附带 NGA 凭据、失败静默、24 小时节流、已升级清除旧提示；发现新版本时头像菜单 / 设置入口 / 关于页展示金色胶囊提示且不占用未读红点；关于页“检查更新”按钮绕过节流立即检查并展示检查中 / 最新 / 有更新（提示前往发布页下载）/ 失败状态；“查看最新版本”外部打开正确 Release 页面，无浏览器时可复制链接 |
| 开源许可 | 无网络时可读取项目及第三方许可；长文本可滚动，关闭后返回关于页 |
| 设置与阅读排版 | `跟随系统` / `浅色` / `深色` 与浅色配色（`默认` / `暖纸`，日间自适应生效）切换及冷启动不闪切；正文字号 / 行高步进边界禁用、行高随字号下限联动、实时预览与恢复默认排版（设置页及单栏/双栏阅读器更多菜单 `阅读排版` 悬浮面板均可用）；双栏右侧面板跨主题引用定位压栈进站内详情并返回原双栏；列表/骰子/编辑器同步生效；`剪贴板链接识别` 与 `自动检查更新` 开关隔离控制（关闭自动检查时不发网络请求仍清理已升级徽章）；`NGA 访问线路` 切换后动态生效；缓存占用计算与 `NagiConfirmDialog` 清理；账号管理 `退出当前账号` 经 `NagiConfirmDialog` 二次确认；历史 / 账号 / 我的档案 / 搜索与设置 / 关于页宽屏 760dp 居中与 320dp 2x 字号不裁切 |
| 本地收藏与历史 | 本地收藏话题账号隔离、Room 2→3 / 5→6 迁移保留数据；历史时间展示、筛选、单条移除与清空（含未收藏进度清理选项）；未收藏阅读进度自动淘汰与收藏进度保护 |
| NGA 收藏版块 | 游客不发请求并可引导登录；已登录读取 `forum_favor2` 区分版块与合集、匹配目录时对齐目录名称与图标（未匹配项保留服务端名称）；版块目录顶部分区、长按菜单、过滤与主题列表更多菜单；支持按账号隔离的本地排序（长按菜单进入排序态拖拽、无障碍上/下移、恢复默认，有本地顺序优先，无则回退 NGA 顺序）；收藏页双标签切换及位置保留、移除确认弹窗；写入确认后即时更新列表、拒绝保留原态、结果不明锁定至刷新核对 |

## 验证边界

通知解析、跳转定位与卡片样式优化（容忍组 `"2"` 无 `"1"`/`"2"` 字段的赞/踩系统通知并消除 `P-2010`、`getPostPage` 在单次 `timeoutSeconds` 预算内通过 `HEAD to=1` 解析目标页并拉取整页、通知路由传入 `PostReference` 并兼容贴条定位、按 `js_notification.js` 区分赞/踩/回复/评论/@提及等摘要并升级旧缓存、首行合并展示并用金色 `GoldTagBadge("未读")` 替代红色标记、以及 Room 保留 200 条通知与非私信系统通知路由守卫）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest :app:verifyThirdPartyNotices` 全部通过；`NotificationProfileTest`、`PostReferenceTest`、`ReadingDatabaseTest`、`NavigationFlowTest`、`CommunityUiTest` 新增回归覆盖上述路径与 `320dp` `2x` 大字号布局。**真实 NGA 只读接口与模拟器实机验证已通过**（`emulator-5554` 登录账号）：`NotificationReadTest` 通过，真实账号点击 `type = 17` 跳至第 1 页 `#11`、点击 `type = 2` 回复通知跳至第 2 页 `#23`，通知列表实机渲染出 `"有人赞或踩了你的回复"` 与 `"非凡x大雕 回复了你的回复"` 并去除 `"NGA"` 占位。**未验证：** 真机表现、未读状态下金色 `未读` 胶囊在真实设备上的视觉观感、TalkBack 实机朗读，以及本次账号数据未涵盖的其他通知类型（如 `3`/`4`/`7`/`8`/`13`/`14`/`15`/`16`）在真实接口下的展示。

分享卡片重设计（默认含贴条/热评/前排回复、`浅色 / 深色 / 暖纸` 卡片切换、静态折叠与媒体标签、统一底部品牌栏与本地二维码）及全局 `暖纸` 浅色主题的本地 **模拟测试通过**：已运行 `./gradlew --no-daemon -PchinaMirror :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（覆盖 `QrCodeEncoderTest`、`PostShareCardTest` 与 `SettingsOptimizationTest` 含 `320dp` + 2x 字号下切换 `暖纸` 主题）。**未验证：** 真机 / 模拟器实际导出 JPEG 图片观感、扫码器对导出二维码的实际识别率、`暖纸` 主题在真实 NGA 帖子富文本及导航栏中的视觉表现，以及 TalkBack 实机朗读效果。

（此前基准：表格合并单元格 / 列宽与版头安全子集、`peekRevision` 会话修订检查、Compose 稳定性配置、超大 UI 文件拆分及 Baseline Profile 已完成本地模拟测试，`BaselineProfileGenerator` 及 `StartupBenchmark` 已在 API 36 `nagi-validation` 模拟器实测，真机启动与帧率收益未验证。）

并发锁、流式图片保存/分享、线路切换回收与工程基线优化（`AccountManager` 写优先异步读写锁避免跨网络持锁阻塞阅读状态落盘、`ImageViewer` 流式格式嗅探与写入消除 30MB `ByteArray` 堆内存峰值、`DynamicDomainNgaClient` 在途引用计数并在安全后回收旧域名客户端、`UserContentViewModel` 增量分页去重、`TopicsScreen`/`SearchScreen` 统一扣除前置项偏移计算自动分页边界、`kapt` 迁移至 `KSP` 并导出 Room v10 Schema）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 -PchinaMirror :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest :app:verifyThirdPartyNotices` 全部通过（SDK 219 项、应用 424 项单元测试 0 失败 0 跳过，lint 0 个错误、23 个警告；`QueuedWriteAccountTest`、`SettingsOptimizationTest`、`UserContentViewModelTest`、`ImageViewerTest`、`PerformanceOptimizationTest` 新增覆盖并发读写锁、引用计数延迟回收、增量去重、流式边界校验与分页头部偏移）；最新调试包已安装至 `emulator-5554`。**未验证：** 设备插桩测试、真机、Android 9 及以下 `CreateDocument` 流式回退与大图实机内存表现。

回复浮窗非阻塞准备与性能/代码质量优化（`ReplySessionViewModel` / `ReplyPopup` 打开即时输入并后台静默执行 `preparePublish`、短回复关闭直接取消不弹放弃确认、双栏阅读器按主题键隔离回复会话、Room 历史/位置/已读状态滞后缓冲淘汰与同位置写入去重、`TopicsViewModel` 增量分页去重、`NgaClient.readPosts` 格式回退在 `Dispatchers.IO` 驱逐空闲连接而不泄漏 `OkHttpClient` 线程池、`ReaderPost` 回调记忆与 `TopicRow` 时间格式化缓存，以及 `Lint` 代码警告清零）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 219 项、应用 419 项单元测试 0 失败 0 跳过，lint 0 个错误、24 个仅依赖版本/KSP/targetSdk 提示性警告）；`ReplySessionViewModelTest`、`ReplyPopupTest`、`ReaderWriteRefreshTest`、`ReadingViewModelTest` 与 `ReadingDatabaseTest` 新增覆盖后台准备即时输入与重试、直接关闭取消回复、双栏切换隔离、重复位置跳过与滞后淘汰。**真实 NGA 只读接口已验证**（`emulator-5554` 登录账号进入 `网事杂谈` 连续点击 100 个主题，修复前因 `evictAll()` 在主线程执行导致回退帖子触发 `NetworkOnMainThreadException` 仅 70/100 成功，切回 `Dispatchers.IO` 后重测 **100/100 成功**）；最新无诊断日志 Debug APK 已安装至 `emulator-5554` 并启动。**未验证：** 设备插桩测试、真机、TalkBack 实机朗读，以及真实账号下的回复/贴条服务端写入确认。

正文图片自适应宽度与全屏长图浏览优化（`PostImageBlock` 按内容宽度等比计算高度、改用 `ContentScale.FillWidth` 与 `Alignment.TopCenter` 消除左右裁切、未加载占位固定为 `140dp` 并点击透传原始图库地址；`ImageViewer` 长图增加 `适宽` 按钮与无障碍 `适宽查看` 操作并修复回退地址保存/分享）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 215 项、应用 386 项单元测试 0 失败 0 跳过，lint 0 个错误、34 个警告）；`ReaderUiTest` 新增覆盖横图/方图等比自适应宽度无左右裁切、长图封顶 `460dp` 与 `长图` 标记及失败重试，`ImageViewerTest` 新增覆盖 `ImageTransform.fitWidth` 坐标计算与全屏 `适宽`/`还原` 交互。**未验证：** 设备集成测试、真机、真实 NGA 图片加载与 TalkBack 实机朗读表现。

主题列表已读状态与新回复感知（Room 7→8 迁移 `topic_read_states` 表及从既有 `positions`/`history` 迁移种子记录、`ReaderViewModel` 在非筛选读取及翻页追加时记录回复基线、`LibraryViewModel.clearHistory(clearUnfavoritedPositions = true)` 联动清理未收藏已读快照、`LocalTopicReadStates` 实时传递至 `TopicsScreen`/`SearchScreen`/`UserContentScreen` 的标题着色、回复数胶囊 `+N`/`+99+`/金色圆点及无障碍语义）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 215 项、应用 384 项单元测试 0 失败 0 跳过，lint 0 个错误、29 个警告、5 个提示）；`ReadingDatabaseTest` 覆盖 7→8 迁移、账号隔离、收藏保护淘汰与清理，`ReadingViewModelTest` 与 `LibraryViewModelTest` 覆盖回复基线记录、追加更新、只看作者不覆盖基线与清空历史联动，`TopicReadStateUiTest` 覆盖状态解析、浅/深色像素对比、无障碍状态与窄屏 2x 大字号布局。**未验证：** 设备集成测试、真机、TalkBack 实机朗读及真实 NGA 接口返回下的列表回退即时刷新表现。

NGA 收藏版块按账号隔离的本地排序（Room 6→7 迁移 `cloud_forum_favorite_order` 表、`LibraryViewModel` 本地优先 + NGA 回退排序合并、`ForumScreen` 长按菜单进入排序态/长按拖拽/无障碍上移下移/恢复默认顺序）的本地 **模拟测试通过**：运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（应用 372 项单元测试 0 失败 0 跳过，lint 0 个错误）；`ReadingDatabaseTest` 覆盖 6→7 迁移与多账号隔离，`LibraryViewModelTest` 覆盖本地顺序优先、未排序项回退 NGA 顺序、账号隔离与重置恢复，`CloudFavoriteForumsUiTest` 覆盖长按菜单进入排序态、无障碍下移持久化与恢复默认顺序。**未验证：** 设备集成测试、真机、真实触控拖拽手势与 TalkBack 实机朗读。

UI/UX 组件规范化与逐页交互一致性优化（新增 `NagiIconAction`、`NagiSearchTextField`、`NagiSheetHeader`、`FrostedDropdownDivider` 与 16 枚 1.6dp 单线矢量图标；统一设置页、收藏/历史页、编辑器、阅读器、搜索框、图片浏览层及贴条/表情面板的图标、按钮、工具栏、菜单和按压反馈）的本地 **模拟测试通过**：最终代码改动后运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 214 项、应用 362 项单元测试 0 失败 0 跳过，lint 0 个错误）；`UiDesignContractTest` 及各页面 UI 回归测试覆盖 48dp 热区、无障碍语义与窄屏 2x 大字号布局。**未验证：** 本次变更的设备集成测试、真机及 TalkBack 实机朗读。

关于页主动更新检测与应用内下载安装（手动“检查更新”按钮绕过 24 小时节流、按 ABI 选择 Release APK、受信任 GitHub HTTPS 重定向校验、`SHA256SUMS` 与签名/包信息一致性校验、下载/校验进度与取消、`REQUEST_INSTALL_PACKAGES` 权限刷新与窄屏 2x 大字号交互）的本地 **模拟测试通过**：最终代码改动后运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 214 项、应用 361 项单元测试 0 失败 0 跳过，lint 0 个错误、33 个警告、3 个提示）；`AppUpdateLogicTest` 与 `AppUpdateFlowTest` / `AboutCheckUpdateUiTest` 覆盖 ABI 选择、`SHA256SUMS` 解析、受信任下载域名校验、下载状态流转、权限刷新、取消恢复、缓存清理与窄屏 2x 大字号各状态展示。**未验证：** 设备集成测试、真机、真实 GitHub Releases 网络/CDN 下载、`PackageManager` 同签名校验通过后的真实系统安装器调起及授权设置页返回体验。

NGA 收藏版块（`forum_favor2` 读取与增删写入、版块目录顶部 `NGA 收藏版块` 分区与长按双入口菜单、主题列表菜单、`FavoritesScreen` 双标签与移除确认弹窗、结果不明锁定与刷新解锁）的本地 **模拟测试通过**：最终代码改动后运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 214 项、应用 357 项单元测试 0 失败 0 跳过，lint 0 个错误、31 个警告、3 个提示）；`FavoriteForumsTest` 覆盖协议解析、空形状边界、登录凭据约束与写入结果策略，`LibraryViewModelTest` 覆盖游客拦截、刷新保留、保存成功即时更新、拒绝与结果不明锁定解锁，`CloudFavoriteForumsUiTest` 覆盖版块目录、主题列表、收藏页双标签与窄屏 2x 大字号交互。**真实 NGA 只读接口已手动验证**（在 `emulator-5554` 登录账号后核验 `forum_favor2` `action=get` 拉取及版块目录名称/图标展示）。**未验证：** 设备集成测试、真机、TalkBack 实机朗读，以及 `forum_favor2` 写入在完整回归中的自动化验证。

主楼分享卡片（顶栏与主楼菜单入口、非首页按需读取、浅/深卡片切换、超长内容截断、隐藏私人标记与 PNG 导出分享）的本地 **模拟测试通过**：最终代码改动后运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 207 项、应用 350 项单元测试 0 失败 0 跳过，lint 0 个错误、31 个警告、2 个提示）；`PostShareCardTest` 覆盖短/长文本与多图截断、顶栏与主楼菜单入口、隐藏本地私人用户标记、浅/深卡片切换、窄屏 2x 大字号弹窗可用性，以及真实 PNG 编码与 `FileProvider` `ACTION_SEND` 分享 Intent；`ReadingViewModelTest` 覆盖首页缓存复用、从第 3 页按需读取第 1 页主楼（不改变当前页）、失败重试及账号退出隔离。**集成测试通过**（API 36 `nagi-validation` 模拟器）：`PostShareCardDeviceTest` 与 `ReaderRenderingTest` 共 2 项插桩测试通过（验证真实 Android RenderThread 下 `GraphicsLayer` 录制导出 PNG 与 `ACTION_SEND` Intent），`app-arm64-v8a-debug.apk` 已安装并启动。**未验证：** 真机、TalkBack 实机朗读、跨 App 真实分享接收及远程图片真实加载渲染表现。

Haze 磨砂玻璃材质、悬浮磨砂面板、点击反馈与高对比主按钮重做（分支 `feat/haze-materials`）的本地 **模拟测试通过**：最终代码改动后运行 `./gradlew --no-daemon --max-workers=1 :nga-sdk:check :app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 全部通过（SDK 202 项、应用 339 项单元测试 0 失败 0 跳过，lint 0 个错误、30 个警告、2 个提示）；**集成测试通过**（仅 API 36 `nagi-validation` 模拟器）：安装最新构建后通过 `am instrument` 运行 `ProgressiveBlurTest`、`GlassMaterialTest`、`ForumDirectoryDeviceTest`、`ReaderRenderingTest` 共 5 项测试全部通过；并在 API 36 模拟器上通过 `screencap` 实机截图核验了收缩至 `topPadding + 10.dp` 的 `ReaderScreen` 顶部渐进磨砂边缘（首楼顶边圆角无虚化遮挡）、浅/深色 `PageJumpSheet`（浅色石墨黑 `#1A1C20` 白字、深色柔白 `#ECEEF2` 黑字）、`ForumScopePickerSheet`（浅/深色）、`showingSubforums`、`RelatedForumsSheet`、`TopicsScreen` 主题详情 `NagiDialog` 与按压反馈；全量仪器测试中的 `ReplyPopupDeviceTest` 未在本次扩展验证中重跑。**未验证：** 真机、API 31–32 设备、TalkBack、物理折叠屏与省电模式真实切换表现。

引用卡片与定位的本地 **模拟测试通过**：197 项 SDK、316 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。覆盖引用解析与 PID 请求、摘要 / 原文面板、显式重试、请求去重及账号隔离，
并回归连续 5000 个回复头、带上下文的非法主题、过期页码与未知分页，以及追加 / 前插期间定位后的继续分页和迟到结果隔离。
跨主题定位的导航接线、返回来源阅读位置、设备集成、真机及真实 NGA 定位接口 **未验证**。

GitHub 反馈流程的本地 **模拟测试通过**：187 项 SDK、305 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。反馈测试覆盖环境字段编码、无分享载荷的外部 Intent、
无浏览器时复制 / 关闭 / 重试，以及窄屏深色 2x 字号下的反馈与许可入口；Issue YAML 语法、
字段 ID 和预填输入契约已检查。**集成测试通过**：在 `emulator-5554` 保留数据安装后，手动确认
关于页反馈入口能打开 Chrome，地址包含正确仓库及三项环境参数，随后返回 App。
模板尚未合入默认分支，GitHub 登录后字段保留、模板校验与真机行为 **未验证**，未提交 Issue。

帖子重复导航修复的本地 **模拟测试通过**：187 项 SDK、300 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。新增测试覆盖列表 / 搜索 / 收藏连点后一次返回、返回后重开，
以及正文链接同主题去重、跨主题逐层返回。lint 首次遇到 FIR 分析器内部异常，使用
`--no-daemon --max-workers=1` 重跑通过；本次未进行设备集成、真机或真实 NGA 接口验证。

**模拟测试通过：** `d723ee2` 的本地基线为 156 项 SDK、264 项应用测试通过，
调试版构建及静态检查通过（0 个错误、28 个警告、1 个提示）。此记录不是所有上述项目的验收结论。

图片浏览层的本地 **模拟测试通过**：5 项测试覆盖缩放中心、倍率与位移边界、双指 / 双击、还原、
关闭重开、切换图片和失败重试；本次全量检查为 163 项 SDK、274 项应用测试通过，Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。这不代表真机手势、TalkBack、旋转或超大图内存已验收。

通知留存与图片上传的本地 **模拟测试通过**：170 项 SDK、282 项应用测试通过，Debug 构建通过；
Room 升级、重开数据库及账号隔离、已读合并、附件参数和编辑器状态有测试覆盖。
lint 首次遇到 FIR 分析器内部异常，使用 `--no-daemon --max-workers=1` 重跑全量检查通过
（0 个错误、27 个警告、1 个提示）。系统照片选择器、真实上传及附件发布、服务端通知保留行为均未实测。

v0.1.4 的 **模拟测试通过**：170 项 SDK、290 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。用户标记覆盖迁移、重启、账号 / 游客隔离、非法输入、保存失败与中英文标签对齐。
**集成测试通过**：模拟器上 2 项用户标记测试通过，使用合成数据验证资料页添加 / 修改 / 删除、长度校验，
以及阅读器中 `菜` / `test` 与作者 / 楼主标签对齐；未改真实账号的标记或执行论坛写入。
Robolectric 原生渲染的编辑弹窗曾出现持续布局 / 空闲检测失败，因此该交互路径由设备插桩覆盖，不将其称为原生渲染问题已修复。

正文排版扩展的本地 **模拟测试通过**：180 项 SDK、296 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。新增覆盖标题、颜色 / 字号、对齐、列表、分隔线、富文本单元格、
嵌套代码边界、引用目标、安全 URL、旧图片 / 相册和骰子；原生渲染模拟测试覆盖窄屏大字号、
标题语义、颜色对比度、用户回调与媒体打开。未进行本次变更的设备集成或真实 NGA 接口验证。

数字实体修复的本地 **模拟测试通过**：187 项 SDK、296 项应用测试、Debug 构建和 lint 通过
（0 个错误、27 个警告、1 个提示）。回归覆盖 JSON / XML / HTML 标题与正文、多层十进制 / 十六进制实体、
链接末尾编码空格、危险 URL、代码原文和转义标签不重新解析。
**集成验证通过 / 真实 NGA 只读接口已验证**：在 `nagi-validation` 重读主题 `47841712`，
标题与正文显示系统 emoji / 空格，界面树未再出现数字实体源码；截图已人工检查，位于
`app/build/ui-captures/numeric-entities-47841712.png`。未执行论坛写入，真机仍未验证。

此前记录的 **集成测试通过** 包括模拟器上的资料来源私信返回、退出确认和表情输入 / 预览；
**真实 NGA 接口已验证** 仅涉及目录、搜索、帖子、用户资料及通知等只读路径。
这些历史检查不是对当前每个页面的重新验收，远端通知读取的副作用也未确认。
生成截图位于 `app/build/ui-captures/`，不是批准的截图基准。

**未验证：** 真机、TalkBack、物理折叠屏、持续动画 / 模糊性能、真实论坛写入和设置传播。
有内容的子板块抽屉仍需视觉与设备检查，全局分页仍需逐页验收，阅读器局部样式仍待用户确认。
曾有间歇性空白页反馈，返回导航回归测试不能证明所有此类问题均已解决。
真实写入测试需批准、专用账号和安全流程，不能为验收而自动操作现有账号。
