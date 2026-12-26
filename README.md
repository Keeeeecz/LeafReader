# 叶读 LeafReader

**网页小说纯净阅读器（Android）· 首个版本 0.5.2**

[下载安装包](https://github.com/Keeeeecz/LeafReader/releases/latest) · [首版需求文档](./docs/PRD.md)

叶读通过 Android 系统 WebView 打开 HTTPS 网页，把小说章节提取为纯文本并重新排版，自动接续同章分页和下一章。它不需要注册账号，也不依赖预置书源：从任意应用分享一个章节链接，点一次「纯净阅读」，之后只需向下滑动。

应用使用 Kotlin Multiplatform 与 Compose Multiplatform 编写。正文识别、章节关系、进度和界面都在共享模块中，Android 端负责网页容器、系统语音和本地存储；共享模块为 iOS 预留了可选的编译目标。

## 安装

| 项目 | 说明 |
| --- | --- |
| 系统要求 | Android 8.0（API 26）及以上，建议把系统 WebView 更新到最新版本 |
| 安装包 | [Releases 页面](https://github.com/Keeeeecz/LeafReader/releases/latest)，当前版本为 `LeafReader-0.5.2-debug.apk`（调试签名，约 9.8 MB） |
| 直接下载 | [LeafReader-0.5.2-debug.apk](https://github.com/Keeeeecz/LeafReader/releases/download/v0.5.2/LeafReader-0.5.2-debug.apk) |

本仓库为私有仓库，安装包链接需要登录有权限的 GitHub 账号才能打开。首次安装时如系统提示「未知来源应用」，请允许本次安装。

## 主要功能

首个版本围绕「从一个章节链接开始，不停顿地读下去」实现，对应[首版需求文档](./docs/PRD.md)中的必交付范围。

- **打开链接**：在首页输入或粘贴章节网址，也可以从其他应用把文本链接分享到叶读；内容里有多条链接时会列出来供选择。应用只打开安全的 HTTPS 网页。
- **轻量浏览**：网页顶部显示真实域名，可以直接在书籍详情页或目录中点进任意章节。识别到章节时，底栏出现「纯净阅读」；没有识别到时，可以从菜单点「尝试提取正文」。
- **正文识别与去广告**：读取已经渲染的页面，提取章标题和正文段落，去掉导航、广告、悬浮层、弹窗、推荐书单和重复页脚。人物对白里出现的推广关键词默认保留，也可以在菜单中选择「减少文字过滤」。
- **同章拼页与跨章续读**：读到页尾自动接上同一章的后续分页，不重复回目；读完本章后，沿站点给出的链接进入下一章。自动续读可以设为「始终」「仅 Wi-Fi」或「关闭」。
- **阅读设置**：可以调整字号、行距、页边距，切换浅色、纸色和夜间主题；调整后停留在当前段落，设置保存在本机。
- **书架与最近阅读**：阅读位置按段落记录，更换字号、切换应用或重启应用后回到原来的段落。书架与最近阅读分别保存，最近阅读最多保留 60 项，可以单条移除或全部清空。
- **异常恢复**：后续内容加载失败时原地重试，不会跳过当前页；无法确认章节顺序时停止拼接，并提示回到原网页，不猜测网址。

## 亮点功能

### 无广告

应用本身不包含广告 SDK、弹窗、推广位或统计追踪组件，权限只有联网、网络状态，以及听书所需的前台服务和唤醒锁。进入阅读后，界面上只有章标题和正文，原网页的广告、推荐卡片和自动跳转不会进入阅读界面。

过滤的范围是阅读视图。打开原网页时，站点仍然可能加载自己的广告资源。

### 听书

在正文上点「听书」，选择系统音色即可开始朗读。听书支持试听、切换引擎与音色、调整语速和音调、选段起读、定时关闭，并在锁屏和媒体通知中控制播放。

朗读只接入 Android 系统的文字转语音，不接入第三方语音 SDK。个别联网的系统音色可能由语音引擎的服务商处理正文，应用会在选择时标明「联网」。

### 繁体自动转简体

打开台灣小說網的章节页并进入纯净阅读后，书名、章名和正文会自动转换为简体。连续阅读、听书、书架和最近阅读显示的也是简体，原网页和站点目录保持原文。

转换使用 [OpenCC](https://github.com/BYVoid/OpenCC/tree/ver.1.4.2/data/dictionary) 词典在本机完成，不联网，也不修改链接。旧版本的阅读进度仍然可以按原文或简体段落定位。转换按词组优先、最长匹配处理，不做地区词汇改写，罕见人名和多义字可能与人工校对的结果不同。

### 其他

- **离线示例**：首页的「渡口来信」是内置的示例小说，不需要网络就能体验纯净阅读、自动接章和阅读设置。
- **本机保存**：网址、阅读进度和偏好只保存在应用的私有存储中，不上传到任何自建服务；应用日志不记录书名、正文或完整链接。
- **跳转保护**：站点自动跳转到其他网站时会拦截并提示，离开当前网站始终由用户确认。

## 已适配站点

通用提取对所有站点生效，以下规则在通用判断的基础上做了修正。

| 站点 | 修正内容 |
| --- | --- |
| m.biqvge99.cc | 数字章节页在首屏内容出现后立即识别，跳过该模板的广告脚本。连接被重置、读写错误或超时时间隔 0.4、1、2.2 秒各重试一次，只重试原链接，不降级为 HTTP，也不忽略证书错误。 |
| m.xsw.tw（台灣小說網） | 服务器只下发站点证书时，在系统校验前补齐公开的中间证书；系统信任库和主机名校验保持不变。按章节正文容器提取，避免混入推荐书目，并自动转换为简体。 |

网页把同一章的分页标成「下一章」时，叶读仍按链接中的章节编号、相邻页码和目标标题判断，分页不会重复回目。

## 开发环境

| 组件 | 版本 |
| --- | --- |
| JDK | 17 |
| Android SDK | Platform 36，Build Tools 36.0.0 |
| Gradle | 8.11.1（由 `gradlew` 自动下载） |
| Kotlin / Kotlin Multiplatform | 2.1.21 |
| Android Gradle Plugin | 8.10.1 |
| Compose Multiplatform | 1.8.2 |
| Android Studio | 当前稳定版 |
| Node.js（仅提取脚本测试） | 20 及以上，需要本机安装 Chrome 或 Edge |

主要依赖：`androidx.activity:activity-compose` 1.10.1、`kotlinx-serialization-json` 1.8.1、`kotlinx-coroutines-core` 1.10.2。

### 构建

用 Android Studio 打开本目录，或者在 `local.properties` 中写入 `sdk.dir` 指向本机的 Android SDK。首次构建需要联网，从 Gradle、Google 和 Maven Central 下载依赖。在项目根目录运行：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`，单元测试报告位于 `app/build/reports/tests/testDebugUnitTest/index.html`。

### 测试正文提取

```powershell
node tests/extract.mjs
```

该脚本用本机的 Chrome 或 Edge 运行提取脚本，会自动在 `.tools` 目录中生成独立的浏览器测试目录。浏览器不在默认位置时，可以用环境变量 `CHROME` 指定可执行文件。

### 项目结构

```
app/src/commonMain/kotlin/com/leaf/reader/   共享模块：首页、阅读器、章节关系、去重、续读状态、繁转简
app/src/commonMain/assets/extract.js          读取页面 DOM，返回结构化正文、候选导航和推广段落索引
app/src/commonMain/assets/opencc/             OpenCC 词典与许可证
app/src/commonMain/assets/sample/             内置示例小说
app/src/androidMain/kotlin/com/leaf/reader/   Android 实现：WebView、系统听书、本地存储、系统分享
app/src/androidUnitTest/  app/src/commonTest/ 单元测试
tests/extract.mjs                            提取脚本的浏览器测试
docs/PRD.md                                  首版需求文档
```

共享模块可以通过 `-Pios=true` 启用 iOS 编译目标，目前还没有 iOS 宿主和实机构建验证。

## 当前边界

- 阅读模式过滤的是显示内容，不在网络层拦截广告请求。原网页通过系统 WebView 加载并允许 JavaScript，站点可以观察到访问和预取。
- 只有存在明确的同源 HTTPS 链接、并且章节顺序可靠时，应用才自动追加内容。番外、复杂重定向、需要点击脚本按钮的页面、图片正文和访问限制可能需要手动操作。
- 应用不建立持久化的正文书库，长时间阅读只保留最近的分段窗口，更早的内容需要从原站重新打开。原站仍可能使用 WebView 缓存和 Cookie；「清空阅读记录」与「清除网站数据」分别操作。
- 听书的后台播放、通知和扬声器输出需要在真机上验收。
- 请不要保存带有敏感参数的私人链接。

## 第三方组件

繁体转简体使用 [OpenCC ver.1.4.2](https://github.com/BYVoid/OpenCC/tree/ver.1.4.2) 的 TWVariants、TWVariantsRevPhrases、TSCharacters 和 TSPhrases 词典，遵循 [Apache-2.0 许可](./app/src/commonMain/assets/opencc/LICENSE)。
