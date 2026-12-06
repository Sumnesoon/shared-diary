# 共享日记关于页定向修复验收报告

核验日期为 2026-12-06。修复源码提交为 a5b6e9a23a7cb5a2df9f31ae8af006aa299f01b1。
生成版本为 2.9.11，versionCode 为 40，包名为 com.ShareDiary。版本递增用于区分修复包和用户原有的 2.9.10（39）。
本报告中的 PASS 仅限对应测试环境和核验范围。

## 1. 已确认的根因

### 版本检查

旧 ReleaseUpdates.checkRelease 首先请求 Supabase，然后直接执行 JSONArray(...).getJSONObject(0)。
真实客户端查询返回 HTTP 200 和 []。管理接口核查 public.app_releases 真实总行数为 0，RLS 开启，anon 和 authenticated 都有 SELECT 权限。
使用真实返回体重放旧解析操作，得到以下异常。

```text
org.json.JSONException: Index 0 out of range [0..0)
    at org.json.JSONArray.get(JSONArray.java:282)
    at org.json.JSONArray.getJSONObject(JSONArray.java:510)
    at com.ShareDiary.ui.ChecksKt$main$1.invokeSuspend(Checks.kt:32)
```

上述堆栈来自 JVM 重放实际远程返回体，手机上的原始 Logcat 尚未取得。它定位了同一 getJSONObject(0) 操作的确定性错误。
失败发生在 GitHub 请求之前。AboutScreen 的 catch 把所有异常统一显示为“检查更新失败，请检查网络后重试”。

实际仓库为公开的 Sumnesoon/shared-diary。通过连接器请求 releases 返回 []，latest 返回 HTTP 404。
旧地址 Sumnesoon/share-dairy 返回 HTTP 404。本地根目录旧 2.9.10（39）APK 内仍含旧地址，上轮 artifacts/releases/v2.9.10 下的修正包含正确地址。仅凭用户截图中的版本号和构建号无法区分这两个包。

本机匿名 GitHub API 请求另外得到 HTTP 403，X-RateLimit-Remaining 为 0，响应信息为 API rate limit exceeded。
这证明测试出口遇到了限流，不能据此认定用户手机也存在相同问题。
成功读取 Supabase 表证明本次数据库查询可到达，不能归因为手机没有联网。

线上版本表的 release_url 约束仍引用旧仓库。即使以后发布正式 Release，向新地址写入元数据也会违反该约束。
已通过 align_android_release_repository_url 迁移将其改为 shared-diary，并复查总行数仍为 0、RLS 开启、匿名 INSERT 与普通用户 UPDATE 权限均为 false。
应用客户端继续使用公开客户端密钥。

### 作者与鸣谢重叠

AboutScreen 将两个 SettingRow 直接传给 PaperCard。PaperCard 内部使用 Box，两个子项默认从同一左上角开始布局。
SettingRow 自身的标题和内容已有 Column。缺少的是两组 SettingRow 外层的垂直布局。
修复在关于页的 PaperCard 内增加 fillMaxWidth 的 Column，并保留原有 SettingRow，组间间距为 4dp。
卡片随内容测量，已有每行 12dp 垂直 padding 和标题/内容间 2dp Spacer，字体继续使用原来的设置页样式。

## 2. 修复实现

- ReleaseLookup 统一校验 GitHub Release、APK 资源和 Supabase 记录。两端均无发布时显示“暂无可用的正式发布版本”，单端缺记录时提示数据未同步。
- GitHub 使用 API URL、User-Agent 和 JSON Accept 请求头。401、403、404、429、5xx 分别处理，403 结合限流响应头判断。
- 请求在 IO 协程执行，单次 HTTP 请求总超时为 15 秒。传输异常记录类型和堆栈，日志省略密钥、请求头、用户数据和响应正文。
- 手动和自动检查使用相同服务，共享进行中的任务。页面退出只取消等待，App 的组合生命周期负责检查任务。
- 自动检查关闭时不请求。自动新版本提示按构建号去重，连续联网回调使用一分钟防抖，实际断网后恢复可再检查。
- 检查时间和成功时间独立保存。失败保留此前核实版本和成功时间，同时保存失败提示。
- 比较以 versionCode 为依据并核验数字 versionName。安装版本高于远程版本时显示明确状态。
- 关于页作者和鸣谢按 Column 垂直排列。继续使用 LightPalette.forSettings 的灰白配色。
- 发布同步脚本在写入元数据前下载 APK、核对字节数及可用的 SHA-256、验证 APK 签名和 AndroidManifest 中的包名/版本/构建号，写入后复核返回字段。
- 正式 Release 已发布并上传 APK，线上版本表已写入 2.9.11（40）；设备验收和界面端到端检查仍未完成。

## 3. 修改文件

| 文件 | 变更 |
| --- | --- |
| app/src/main/java/com/ShareDiary/ui/AboutScreen.kt | 作者/鸣谢 Column、共享检查状态、失败提示和成功检查时间 |
| app/src/main/java/com/ShareDiary/ui/ReleaseUpdates.kt | 分类异常、共享请求、持久化状态、自动检查 |
| app/src/main/java/com/ShareDiary/ui/ReleaseLookup.kt | 提取双来源解析与校验，用于真实请求及隔离测试 |
| app/src/main/java/com/ShareDiary/ui/ReleasePolicy.kt | HTTP 失败分类与输入校验 |
| app/src/main/java/com/ShareDiary/ui/SharedDiaryApp.kt | 为版本服务提供 App 组合生命周期协程作用域 |
| app/build.gradle.kts | 版本 2.9.11（40） |
| scripts/ReleasePolicyCheck.java | 扩展版本比较和 HTTP 分类测试 |
| scripts/sync_release.py | 下载、签名、实际 APK 版本及元数据核验 |
| CHANGELOG.md | 更新修复记录 |

线上数据库执行了此前已入库的 supabase/008_release_repository.sql 对应迁移。

## 4. 验证结果

隔离 JVM 测试运行实际 ReleaseUpdates、ReleaseLookup 和 ReleasePolicy 源码。
Android Context、SharedPreferences、网络状态、Compose 状态和 OkHttp 传输由测试替身提供，因此下列服务逻辑 PASS 不代表 Android 界面端到端 PASS。
独立测试输入均未写入生产数据库。

| 测试 | 状态 | 范围及结果 |
| --- | --- | --- |
| 当前版本等于远程最新版本 | PASS | JVM 解析和数字比较，返回无新版本 |
| 当前版本低于远程版本 | PASS | JVM 返回新版本 |
| 当前版本高于远程版本 | PASS | JVM 返回无升级，代码显示高于远程正式版 |
| 2.9.9、2.9.10、2.9.11、3.0.0 比较 | PASS | 实际编译产物运行 ReleasePolicyCheck，共 24 项检查 |
| GitHub 仓库不存在 | PASS | 旧地址真实 404，模拟响应验证分类 |
| GitHub Release 不存在 | PASS | 真实 latest 404、列表 []；模拟响应验证无发布提示 |
| GitHub 限流 | PASS | 匿名真实 403/剩余额度 0；模拟 403/429 验证分类和缓存保留 |
| GitHub 401、普通 403、5xx | PASS | HTTP 分类函数测试 |
| 网络断开与恢复 | PASS | JVM 网络状态替身，恢复后自动服务再次成功 |
| 手机网络断开与恢复 | NOT TESTED | 无可用设备，模拟器启动失败 |
| Supabase 查询 | PASS | 真实客户端 HTTP 200，返回 [] |
| Supabase 表、权限、RLS | PASS | 管理接口确认表存在、0 行、只读授权、RLS 策略 |
| Supabase 请求失败 | PASS | 模拟 503，未覆盖有效缓存 |
| GitHub 与数据库不一致 | PASS | 模拟缺记录和更新说明不一致，拒绝确认最新 |
| 空值与类型异常 | PASS | 模拟 version_code 为 null，明确失败 |
| 手动检查服务 | PASS | JVM 调用同一生产服务 |
| 自动检查与重复回调 | PASS | JVM 开关、提示、防抖 |
| 自动开关关闭 | PASS | JVM 请求计数为 0 |
| 同时重复检查 | PASS | 两个调用共享一轮 GitHub 和 Supabase 请求 |
| 设置与已核实信息重新读取 | PASS | JVM 共用持久化存储替身后重建服务 |
| App 实际重启后持久化 | NOT TESTED | 设备环境未就绪 |
| 页面退出/再次进入的界面交互 | NOT TESTED | 已检查作用域设计，尚无运行验证 |
| 作者与鸣谢布局代码 | PASS | 外层 Column，原有文字完整，内容自适应高度 |
| 默认/放大字体、不同宽度与密度 | NOT TESTED | 模拟器启动崩溃，缺实际渲染截图 |
| 深色模式下关于页灰白外观 | NOT TESTED | 代码固定浅色 palette，设备渲染未验证 |
| 正常版本检查的真实成功链路 | PASS（数据） | 真实 GitHub Release 与线上版本记录一致，服务层按 verifyRelease 规则复核；手机界面仍未验收 |
| 正式 Release 与下载资源 | PASS | v2.9.11 已发布，APK 附件可下载且 SHA-256 与本地包一致 |
| 发布同步脚本 | PASS | 隔离的 8 个场景，包含真实 APK 文件与真实 aapt/apksigner 核验 |
| Release 和 Debug 构建 | PASS | 最终日志 BUILD SUCCESSFUL，85 项任务 |
| Release lintVital | PASS | 最终构建通过 |
| APK 包名、版本、构建号 | PASS | aapt 确认 com.ShareDiary / 2.9.11 / 40 |
| APK 签名与旧版一致 | PASS | apksigner 验证，两包证书 SHA-256 相同 |
| GitHub Actions 构建与版本测试 | PASS | 运行 47615649967 已完成且结论为 success |
| GitHub 源码同步 | PASS | 已回读远程 main 指向修复提交，本地 main 也已对齐 |

发布脚本八项隔离场景为成功同步、下载失败、下载长度不足、摘要错误、缺 APK、草稿 Release、Manifest 版本不符、写入返回数据不符。
其中成功输入专用于测试，不代表线上已经存在该版本。

## 5. APK 与日志

修复 APK 文件名为 shared-diary-2.9.11-40.apk。
SHA-256 为 A91FFE435FE8BDCF5E002AAFCB34B3A307876B44D232084118BEC4B38D069B8B。
签名证书 SHA-256 为 bc0a90ead65bf241e6bd26ca321ec4ca64aa5d646617f7e01bae4096be5ad1fa。

本地 artifacts/about-fix-2.9.11 中交付 APK 和测试证据包。
证据包保存构建尾部日志、JVM 测试输出、旧解析异常重放、发布脚本测试结果和相关测试替身源码。

## 6. 运行截图与剩余阻塞

当前无法提供实际运行截图。ADB 起初无连接设备；隔离模拟器尝试中先遇到目录写入/路径编码问题，
调整工作目录后又在软件渲染和关闭 GPU 两种启动方式下以 -1073741819（0xC0000005）退出，未进入 Android 可操作状态。
硬件加速检测也提示 Windows Hypervisor Platform 配置未就绪。
运行截图、放大字体/不同密度的显示验收、手机生命周期和持久化测试均标记 NOT TESTED。

生产发布链路已完成：正式 Release v2.9.11 已发布并上传 APK，实际下载核验通过，线上版本表已写入 2.9.11（40）。
设备运行截图和界面端到端验收仍为 NOT TESTED，不影响已发布的安装包与版本记录。

## 7. 正式发布与版本表同步

2026-12-06 完成 GitHub 正式发布和线上版本表登记。

| 项目 | 结果 |
| --- | --- |
| Release 页面 | https://github.com/Sumnesoon/shared-diary/releases/tag/v2.9.11 |
| 标签 | v2.9.11，指向提交 adbc268510c9f148890c1e96b1696faaeb2269f8 |
| 标题 | 共享日记 2.9.11（40） |
| 附件 | shared-diary-2.9.11-40.apk，7189589 字节，state=uploaded |
| 实际下载 | 7189589 字节，SHA-256 A91FFE43…069B8B，与本地包一致 |
| latest 接口 | HTTP 200，非草稿、非预发布，latest 指向该版本 |
| 版本表记录 | platform=android，version_name=2.9.11，version_code=40，release_url 与 Release 页面一致 |
| 同步工作流 | run 47619134149 重跑后 success |
| 一致性复核 | 标签、页面地址、附件、更新说明、发布时间共九项逐项 PASS |

随后新增的源码提交不影响该标签指向的已发布构建。
