# Typecho 客户端（Android）

用 Kotlin + Jetpack Compose 编写的 Typecho 博客 Android 客户端，通过 Typecho 自带的 XML-RPC 接口（MetaWeblog API）管理文章。无需在博客安装任何插件。

## 功能

| 模块 | 能力 |
| --- | --- |
| 站点管理 | 多站点、自动探测 XML-RPC 地址、连接测试、密码用 Android Keystore（AES/GCM）加密保存 |
| 文章列表 | 最近文章、下拉刷新、按状态筛选（已发布 / 草稿 / 私密 / 待审核）、本地搜索标题/标签/分类 |
| 文章阅读 | 客户端渲染 Markdown（标题、列表、代码块、表格、引用、图片等），适配深色模式与系统字体缩放 |
| 文章编辑 | 新建 / 编辑、Markdown 工具条、分类多选、标签、Slug、状态、允许评论/引用、插入 `<!--more-->` 摘要分割线 |
| 媒体上传 | 从相册选图上传到 Typecho 媒体库，并自动把图片 Markdown 插入到光标处 |
| 文章删除 | 列表页和详情页均可删除，带二次确认 |
| 自动更新 | 启动自动检查 GitHub Release 更新清单，手动入口在首页顶栏；下载后校验 SHA-256，通过系统安装器升级 |

## 环境要求

- JDK 17 及以上
- Android SDK Platform 35、Build-Tools 35.0.0（`compileSdk = 35`，`minSdk = 24`）
- 首次构建需要联网下载 Gradle 8.9 与依赖（已在 `settings.gradle.kts` 配置阿里云镜像，官方仓库作为后备）

## 构建

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

也可以直接用 Android Studio（Ladybug 及以上）打开项目根目录运行。

运行单元测试（XML-RPC 编解码、Typecho API 协议交互、Markdown 渲染与安全净化、状态核验、图片格式识别、更新清单解析与安装包校验，共 57 个用例）：

```bash
./gradlew testDebugUnitTest
```

## 正式签名与 CI 发布

Release 包使用固定正式密钥签名（RSA 2048 / JKS，有效期 10000 年），证书 SHA-256：

`4D:9A:70:5F:F0:66:F0:33:5D:1D:18:D8:EF:EA:95:28:7A:42:66:8C:46:20:72:BB:CB:7C:17:66:85:36:E5:92`

签名参数通过环境变量（CI）或 `local.properties`（本地，已 gitignore）注入，密钥文件不入库：

| 环境变量 | `local.properties` 键 | 说明 |
| --- | --- | --- |
| `TYPECHO_KEYSTORE_FILE` | `signing.keystoreFile` | `.jks` 文件路径 |
| `TYPECHO_STORE_PASSWORD` | `signing.storePassword` | keystore 密码 |
| `TYPECHO_KEY_ALIAS` | `signing.keyAlias` | 密钥别名（`typecho-release`） |
| `TYPECHO_KEY_PASSWORD` | `signing.keyPassword` | 密钥密码 |

本地构建正式包：

```bash
export TYPECHO_KEYSTORE_FILE=/path/to/typecho-release.jks
export TYPECHO_STORE_PASSWORD=...
export TYPECHO_KEY_ALIAS=typecho-release
export TYPECHO_KEY_PASSWORD=...
./gradlew assembleRelease bundleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
#       app/build/outputs/bundle/release/app-release.aab
```

GitHub Actions（`.github/workflows/build.yml`）：

- 推送 `main` 或发起 PR：编译 Debug 包并运行 57 个单元测试。
- 推送 `v<versionName>` 标签（如 `v1.1.0`）：先跑测试，再核对标签与 `versionName` 一致、从 Secrets 解码正式密钥、构建并校验 v2/v3 签名，生成 `latest.json` 后创建 Release 上传 APK、AAB 与更新清单。

发布前需在仓库 **Settings → Secrets and variables → Actions** 配置 4 个 Secret：`TYPECHO_KEYSTORE_BASE64`（keystore 文件 Base64 文本）、`TYPECHO_STORE_PASSWORD`、`TYPECHO_KEY_ALIAS`、`TYPECHO_KEY_PASSWORD`。缺任意一项时发布任务会明确失败，不会产出未签名包。

## 自动更新

应用从 `https://github.com/xfm0797/typecho-android/releases/latest/download/latest.json` 读取更新清单（由 CI 在发布 Release 时生成并附到同一 Release），包含 `versionCode`、`versionName`、`apkUrl`、`apkSize`、`sha256`、`releaseNotes`、`publishedAt`。

- 启动时自动检查（6 小时内不重复；点「稍后」跳过的版本不再自动提示），首页顶栏提供手动「检查更新」入口。
- 仅当清单中的 `versionCode` 高于当前版本时提示；下载地址限定在 `https://github.com/xfm0797/typecho-android/releases/download/` 前缀下，下载时流式计算 SHA-256 并与清单比对，不匹配则删除临时文件。
- Android 8+ 安装非商店 APK 需允许「安装未知应用」：未授权时弹窗提供「前往授权」与「已授权，安装」，通过 FileProvider 调起系统安装器。

当前版本 `1.1.0` 的验证情况：

- `assembleDebug` 构建成功（debug 签名，约 17 MB），0 error / 0 warning。
- `assembleRelease` / `bundleRelease` 构建成功（正式签名，APK 约 12 MB、AAB 约 11 MB），`apksigner verify` 通过 v2/v3 签名并核验证书指纹。
- 57 个单元测试全部通过（`XmlRpcTest` 9、`TypechoApiTest` 22、`MarkdownTest` 11、`FormatsTest` 4、`PostStatusTest` 2、`UpdateCheckerTest` 9）。
- 另在本机用 PHP 8.3 搭建了真实 **Typecho 1.2.1** 站点（SQLite），用 `TypechoApi` 跑通端到端流程：自动探测端点、读取分类、新建 Markdown 文章（前台正确渲染标题/加粗/列表/代码块）、草稿保存与发布、已发布文章原地编辑、正文往返一致、图片上传、文章删除；`xmlrpcMarkdown` 开/关两种服务端配置均验证通过。
- UI 层未在模拟器/真机上跑过，首次安装后如遇界面问题请结合 Logcat 排查。

## 更新记录

### 1.1.0 — 自动更新

| 类别 | 内容 |
| --- | --- |
| 自动更新 | 首页顶栏新增「检查更新」入口，启动时自动检查（6 小时节流、可跳过该版本）；读取 Release 的 `latest.json` 获取版本信息与更新说明 |
| 安全 | 下载地址前缀白名单约束；流式校验 SHA-256，失败即删除临时文件；通过 FileProvider 调起系统安装器并引导未知来源授权 |
| CI | 发布任务自动生成 `latest.json`（版本号、APK 地址、大小、SHA-256、更新说明）并随安装包上传 |

### 1.0.3 — 第二轮代码评审与优化

| 类别 | 修复内容 |
| --- | --- |
| 草稿状态 | `getPost` 与列表状态冲突时，新增 `getRecentPosts` 交叉核验：1.2.x 真实草稿不会被显示/保存成已发布，已在 Web 后台发布的文章也不会被旧草稿提示误改回草稿；同时修复详情页从编辑页返回后草稿状态回归的问题 |
| 请求并发 | 列表页静默刷新不再吞掉用户的手动刷新；详情页加载与刷新统一取消旧请求，删除中/已删除时不再刷新 |
| 安全 | 密码加密失败不再降级为 Base64 明文落盘，改为明确提示并拒绝保存（仍兼容读取旧版本已落盘的明文数据）；XML 解析校验响应根节点；Markdown 渲染隔离生成的 HTML 片段，避免强调语法污染链接 URL，并拦截实体混淆的危险协议；HTML 净化补充 `svg`/`math`/`srcset` 等 |
| 存储 | 站点列表使用同步提交；删除站点与更新最近使用时间直接操作 JSON 条目，不再全量重加密所有站点密码 |
| 编辑器 | 保存期间禁用所有输入控件与工具条，避免编辑内容与提交快照不一致；图片上传按文件头魔数校验格式，不再仅依赖系统返回的 MIME |
| 协议 | Markdown 标记统一规范化为独占一行；认证失败（HTTP 401/403）在探测阶段立即停止回退；WebView 外链跳转失败时不再回退给 WebView 自行加载 |

### 1.0.2 — Typecho 1.2.x 兼容

| 类别 | 改进内容 |
| --- | --- |
| Markdown 写入 | Typecho 1.2.x 安装后默认 `xmlrpcMarkdown=0`，服务端不会给正文加 `<!--markdown-->` 标记，导致客户端写入的 Markdown 被前台当 HTML 原样输出。现在 Markdown 模式下由客户端附带标记并换行（`<!--markdown-->\n正文`），服务端开启该选项时多出的一层标记也不影响 HyperDown 渲染 |
| Markdown 读取 | 兼容三种服务端处理结果：1.2.x 关闭选项时服务端剥掉标记只留下换行、1.2.x 开启选项时保留客户端写入的标记、1.3.x 不带标记；去掉标记与开头空行，保证反复编辑保存不会累积空行 |
| 草稿状态 | Typecho 1.2.x 的草稿行存储为 `type=post_draft` + `status=publish`，`getRecentPosts` 会正确返回 `draft`，但 `getPost` 只读 `status` 会返回 `publish`。现在列表/详情把已知状态带入编辑页，打开草稿再保存不会被误发布；从详情返回后的刷新以服务端最新状态为准 |
| 界面 | 站点编辑页的 Markdown 说明改为“自动附带标记，无需手动开启 XML-RPC Markdown” |

### 1.0.1 — 代码评审与加固

| 类别 | 修复内容 |
| --- | --- |
| 安全 | Markdown 链接/图片仅允许 http/https/mailto（链接）与相对地址，拦截 `javascript:`、`data:` 等协议；HTML 模式内容净化脚本/样式/iframe/表单、`on*` 事件属性及混淆协议；WebView 仅放行 http/https/mailto/tel 并拦截 `intent:`、`file:` 等，同页锚点保留页内滚动，释放时销毁 WebView，允许 https 页面加载 http 图片；XML 解析补充外部 DTD/Schema 禁用 |
| 协议 | `discover` 拒绝非 http/https 地址；只填域名 + xmlrpc 路径时也支持 HTTPS 失败后回退 HTTP；多候选失败时优先保留可读的业务错误（404/fault）而非网络异常 |
| 编辑体验 | 保存中或上传中按返回键改为提示而非弹出“放弃修改”；站点被删除后“重试”会重新读取站点而非清空错误；保存时站点缺失、删除时站点缺失均给出明确提示；站点/文章加载失败状态区分 |
| 图片上传 | 流式读取并在超过 10 MB 时立即中止，避免大图占满内存；文件名精确到毫秒并加随机数，避免同一秒上传互相覆盖；兼容协议相对（`//`）返回地址；读取 MIME 移到 IO 线程 |
| 界面 | 搜索框自动聚焦；列表卡片改用 `ElevatedCard(onClick)` 保证水波纹与圆角裁剪；编辑器与站点表单支持 `imePadding` 避免键盘遮挡；删除确认文案统一为“删除后无法恢复”（Typecho 无回收站） |
| 其他 | 删除无用分支与无用导入；修正已弃用的 `OpenInNew` 图标引用 |

## 使用说明

1. 在 Typecho 后台打开 **设置 → 基本 → XML-RPC 接口**，选择“打开”或“仅关闭 Pingback 接口”。
2. 打开 App，点击“添加站点”，填写站点地址和后台账号密码：
   - 站点地址可以只填域名（如 `https://example.com` 或 `example.com`），客户端会依次尝试
     `https://域名/index.php/action/xmlrpc`、`https://域名/action/xmlrpc`；未写协议时还会回退尝试 `http://`。
   - 也可以直接填写完整的 `https://你的站点/index.php/action/xmlrpc`。
   - 站点名称留空时自动使用博客标题。
3. 账号至少需要 **贡献者** 权限；编辑、删除文章需要 **编辑** 及以上权限。
4. **用 Markdown 写作**：添加站点时保持“Markdown 模式”开启即可，兼容 **Typecho 1.2.x 与 1.3.x**。
   - 客户端请求时使用 `plain-text` User-Agent，读取到的是 Markdown 原文；写入时自动附带 `<!--markdown-->` 标记，因此 Typecho 1.2.x 即使没有打开“在 XMLRPC 接口中使用 Markdown 语法”，文章也能正常按 Markdown 渲染。
   - 如果站点已手动开启该选项，服务端会再附加一层标记（存储为两个标记）；实测前台渲染正常，客户端读取时也会两层一起去掉。
   - 关闭“Markdown 模式”后按 HTML 原文读写，适合使用纯 HTML 写作的站点。

## 协议实现说明

所有请求发往 Typecho 的 XML-RPC 端点，使用的方法：

| 场景 | XML-RPC 方法 | 说明 |
| --- | --- | --- |
| 探测/验证站点 | `metaWeblog.getUsersBlogs` | 返回 `blogName`、`url`，用于填充站点信息 |
| 文章列表 | `metaWeblog.getRecentPosts` | Typecho 服务端按最近 N 篇返回，包含所有状态 |
| 文章详情 | `metaWeblog.getPost` | 见下方“正文拼接” |
| 新建文章 | `metaWeblog.newPost` | 同时传 `post_status` 与 `publish` 布尔值 |
| 编辑文章 | `metaWeblog.editPost` | `postId` 以 `<int>` 发送（Typecho 方法签名是强类型 int） |
| 删除文章 | `metaWeblog.deletePost` | Typecho 将其映射到 `bloggerDeletePost(blogId, postId, user, password, publish)` |
| 分类列表 | `metaWeblog.getCategories` | 提交文章时 `categories` 传分类**名称**，名称不存在时 Typecho 会自动新建分类 |
| 上传图片 | `metaWeblog.newMediaObject` | 返回 `url` |

几处容易踩坑的服务端行为，客户端已做适配：

- **获取 Markdown 原文**：User-Agent 中携带 `plain-text`，命中 Typecho `XmlRpc::getPostExtended` 的预留分支，避免拿到渲染后的 HTML。
- **正文被拆分**：Typecho 读取文章时会以 `<!--more-->` 把正文拆成 `description` 和 `mt_text_more` 两段，客户端读取时按 `\n<!--more-->\n` 拼回，写入时整段放在 `description`。
- **Markdown 标记**：存储层会在 Markdown 正文前加 `<!--markdown-->`。Typecho 1.2.x 默认关闭 `xmlrpcMarkdown`，只有 Web 后台保存文章时才会加标记，XML-RPC 写入不会；客户端会在写入时自行附带标记，读取时按前述三种情况去重并清理开头空行。
- **状态映射**：Typecho 使用 WordPress 风格状态，读取的 `pending` 对应 Typecho 的“待审核”；`hidden` 会被服务端映射为 `publish`，因此客户端不提供“隐藏”状态。
- **草稿状态（1.2.x）**：已验证 Typecho 1.2.1 的 `metaWeblog.getPosts` 会返回草稿的 `post_status=draft`，但 `metaWeblog.getPost` 对同一篇草稿返回 `publish`（草稿行数据库里是 `type=post_draft`、`status=publish`）。当两者冲突时，客户端再用 `getRecentPosts` 核验真实状态：仍为草稿则保留草稿，已发布则以最新状态为准。列表中已发布文章若存在未发布改稿也会显示为草稿，保存时只更新草稿不影响已发布正文。
- **认证失败**：服务端返回 fault code `403`（“无法登录, 密码错误”），探测阶段遇到 403 会立即停止回退并提示，不再无谓尝试其它地址。
- **PHP 警告污染响应**：若站点开着 `display_errors`（尤其 PHP 8.4+ 的 Deprecated 提示），XML 前会混入 HTML，客户端会提示“服务器返回了无法解析的内容”并截取原文片段。

## 目录结构

```
app/src/main/java/com/xfm/typecho/
├── MainActivity.kt / TypechoApp.kt        # 入口与依赖容器
├── data/
│   ├── model/Models.kt                    # Site / Post / PostDraft / PostStatus 等模型
│   ├── net/XmlRpc.kt                      # 自研 XML-RPC 编解码 + Base64 + 值读取扩展
│   ├── TypechoApi.kt                      # Typecho 接口封装、端点探测、错误信息
│   ├── SiteStore.kt                       # 多站点本地存储（SharedPreferences + JSON）
│   └── SecretBox.kt                       # Keystore AES/GCM 密码加解密
├── ui/
│   ├── AppNav.kt                          # 导航图与 ViewModel 工厂
│   ├── theme/Theme.kt                     # Material 3 主题（动态取色 + 深色模式）
│   ├── sites/                             # 站点列表、添加/编辑
│   ├── posts/                             # 文章列表、筛选、搜索、删除
│   ├── detail/                            # 文章详情（WebView 渲染）
│   └── editor/                            # 文章编辑器、Markdown 工具条、图片上传
└── util/
    ├── Markdown.kt                        # 轻量 Markdown → HTML 渲染器
    ├── Formats.kt                         # 日期/摘要格式化
    ├── Errors.kt                          # 异常 → 中文提示
    └── Intents.kt                         # 调用系统浏览器
```

## 已知限制

- 文章列表一次拉取最近 100 篇：`metaWeblog.getRecentPosts` 只有数量参数，没有分页偏移；如需更多文章可在 `PostsViewModel` 中调整 `count`。
- 暂未实现评论管理、页面（Page）管理和自定义字段编辑。
- Release 包已使用正式签名（APK Signature Scheme v2/v3），但未启用 R8 代码压缩（`isMinifyEnabled = false`），安装包体积偏大。
- Typecho 1.3.0 正式版的 `metaWeblog.editPost` 存在“编辑旧文章会新建一篇”的服务端 Bug（官方后续代码已修复），编辑已有文章若出现重复，请升级服务端。
- Typecho 1.2.x / 1.3.x 在 `xmlrpcMarkdown=0` 时，`getPostExtended` 会对返回正文执行 `Common::fixHtml()`：若正文最后一个 `<` 之后没有 `>`（例如 Markdown 中的 `1 < 2` 出现在末尾），返回给客户端的正文会被截断。这是服务端行为，客户端无法绕过；遇到时可在站点开启“在 XMLRPC 接口中使用 Markdown 语法”避免，或先在 Web 后台确认正文完整。
- Typecho 1.2.x 开启 `xmlrpcMarkdown` 时，客户端写入的文章会存储两个 `<!--markdown-->` 标记（客户端一个 + 服务端一个），前台渲染与客户端读写均正常，但在 Web 后台的文章编辑框中会看到多出一行 `<!--markdown-->`，属已知现象。
- 站点若使用自签名 HTTPS 证书，请把站点地址改为 `http://` 或为设备安装证书。
