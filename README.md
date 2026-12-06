# 共享日记 · Shared Diary

和朋友一起写一本日记。创建日记本，把邀请码发给同伴，就可以一起记录日常、阅读彼此的文字，或选中一句话留下批注。

[查看 Android 版本和下载 APK](https://github.com/Sumnesoon/shared-diary/releases)。发布后，展开对应版本的 Assets，下载以 .apk 结尾的安装包。

## 主要功能

创建或加入日记本、成员管理、按日浏览、写作与协作编辑、整篇评论、段落批注、特别关注和悬浮提醒。每日提醒遵循凌晨四点的日记日期分界。日记本「更多」包含通知设置和外观模式，「通知设置 → 关于」提供版本检查。

## 源码与环境

| 目录 | 用途 |
|---|---|
| app/src/main/java/com/ShareDiary | Kotlin 原生界面、业务状态、网络、提醒和存储 |
| app/src/main/res | Android 图标、主题、图片及 XML 资源 |
| supabase | 数据库定义、权限和迁移脚本 |
| scripts、.github/workflows | 发布信息校验与同步 |

使用 JDK 17、Gradle 8.7、Android SDK 34 和支持 AGP 8.5.2 的 Android Studio。最低 Android 7.0（API 24）。界面使用 Jetpack Compose Material 3，远端认证与数据访问使用 Supabase 和 OkHttp。

## 本地构建

1. 用 Android Studio 打开含 settings.gradle.kts 的项目根目录，安装 SDK 34，配置 Gradle JDK 17 ，使用工程自带的 Gradle Wrapper。
2. 复制 client.properties.example 为 client.properties，填入自己项目的 Supabase HTTPS 地址和 publishable key。旧服务参数仅供旧数据迁移使用。新后端可按 supabase 目录中的编号检查并执行对应脚本；已有后端先核对迁移记录。007 是本次唯一新增的数据库结构。
3. 运行 ./gradlew :app:assembleDebug（Windows 使用 gradlew.bat）。调试包在 app/build/outputs/apk/debug/。发布维护者将 signing.properties.example 复制为 signing.properties，填入本机签名配置，然后运行 ./gradlew :app:assembleRelease。APK 在 app/build/outputs/apk/release/。
4. 安装测试时使用独立测试本及账号。签名密钥、口令、生产客户端配置、服务端管理密钥及用户内容均应留在版本控制之外。

已部署 007 的数据库需执行 `supabase/008_release_repository.sql`，将发布网址迁移到当前仓库。

## 获取与发布版本

正式 APK 在本仓库 Releases 的最新正式版本中。应用自动检查默认关闭，可在「关于」手动开启。客户端同时核对 Supabase 公告、GitHub 最新正式标签、页面及包含构建号的 APK 下载地址。没有一致记录时检查会报告失败。

每次功能更新先获取远端 main，检查并合并变化，再修改、构建、回归、更新 app/build.gradle.kts 和 CHANGELOG.md。提交已审查的文件并正常推送。远端有新增提交时先整合并重测，禁止强制推送。

发布时在已推送且通过测试的提交创建 v<versionName> 标签，将签名 APK 命名为 shared-diary-<versionName>-<versionCode>.apk。用该标签创建 GitHub Release 草稿，填好说明，上传 APK 后发布为最新正式版本。示例文件名为 shared-diary-2.9.10-39.apk。

在 GitHub 的 release 环境配置 SUPABASE_URL 变量和 SUPABASE_SERVICE_ROLE_KEY 私密值，限制环境访问权限。发布事件触发 release-metadata.yml。它复核 GitHub 的真实 Release 和附件后写入 Supabase。同步失败可在该标签重新运行工作流。客户端只有查询权限。每次交付记录 GitHub 地址、提交、版本、Release 链接及实际同步状态。

## 更新与署名

详细变更见 CHANGELOG.md。

作者：Wanpoyal

鸣谢：陪伴我的人们
