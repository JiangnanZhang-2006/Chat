# Chat

[正式安装包](https://github.com/JiangnanZhang-2006/Chat/releases/latest)覆盖 Windows x64、Windows x86 和 Apple 芯片 Mac。安装包带 Java 运行时、JavaFX、本地服务端和 H2。

- 云端模式默认连接 `frp-shy.com:57439`，通过 TLS 验证服务端身份。云端账号和记录保存在服务端的 MySQL。
- 云端连接失败时首页显示原因，自动切换到本地模式。也可以在首页手动切换。本地服务使用本机回环地址，两份客户端可以同时用不同的本地账号聊天。本地数据独立保存在用户的应用数据目录，应用退出后记录仍在。macOS 的数据目录为 `~/Library/Application Support/Chat`，Windows 为 `%APPDATA%/Chat`。
- 更新清单带 Chat 的发行签名。安装包尚未使用 Apple Developer ID 或 Windows 代码签名证书，系统可能提示来源验证或受组织安装策略限制。

macOS 上，Chat 在后台时点击图标会切回原窗口，已在前台时再点一次会新建登录窗口。Windows 上再次打开桌面快捷方式会新建登录窗口。每个窗口都能使用不同的云端或本地账号，关闭窗口只结束该窗口的会话。所有本地模式窗口共用本机的服务端和数据库。

登录页右上角和聊天窗口左下角的账号菜单都可以开启「减少动态效果」。开启后，页面、弹窗和新消息只做短暂淡入，按钮按下时不再缩放。设置保存在本机，同一系统用户的 Chat 窗口共用。

## 应用内更新

从支持 OTA 的安装包启动后，Chat 会在后台检查正式版。发现新版时，可以选择「更新并重启」或「稍后」。下载期间可以继续聊天，安装前需要关闭其他 Chat 窗口。安装保留本地数据，完成后会打开一个新的登录窗口。macOS 上请先把 Chat 拖到「应用程序」或其他可写位置再运行。

macOS 上，从「应用程序」启动 Chat 会弹出已安装版本及更早版本的闲置 Chat 安装镜像，避免镜像里的应用出现在搜索结果中。

登录后，也可以在左下角账号菜单选择「检查更新」。

Windows x86 版请到 GitHub Releases 手动下载新版安装包。

Windows 7 SP1 32 位需要通用 C 运行库。安装程序会检查运行库，缺失时请安装 [微软 KB2999226（32 位）](https://www.microsoft.com/en-us/download/details.aspx?id=49077) 并重启，再运行 Chat 安装包。

更新默认先访问 GitHub Releases，再尝试 `gh-proxy.com`、`gh.monlor.com`、`gh.996986.xyz`、`ghfast.top`。可用环境变量 `CHAT_UPDATE_MIRRORS` 按逗号分隔配置备用 HTTPS 站点，设为空字符串时只走直连。所有源都使用同一签名清单，安装前会验证 Ed25519 签名及安装包大小和 SHA-256。

## 构建试装包

在目标系统上使用同架构 JDK 21、Maven。macOS 构建机需要可用的 Xcode 命令行工具；Windows 构建机另外需要 WiX 3。参见 [jpackage 文档](https://docs.oracle.com/en/java/javase/21/jpackage/packaging-overview.html)。

```text
mvn -B clean package dependency:copy-dependencies "-DincludeScope=runtime"
java packaging/BuildInstaller.java
```

产物在 `target/installers`。可通过环境变量 `CHAT_ONLINE_ENDPOINT` 覆盖默认的 `域名:端口`，通过 `CHAT_ONLINE_TRUST_PEM` 提供对应的公开信任证书文件。证书名称必须匹配实际域名。构建接受公开证书，服务端的密钥库和密码由部署者单独保管。项目内的公开证书用于当前默认服务端。

构建 Windows 32 位版时，先用 Windows x64 JDK 21 运行上述 Maven 命令，再用 [Windows x86 Liberica JDK 21 Full](https://bell-sw.com/pages/downloads/) 的 `bin/java.exe` 运行 `packaging/BuildInstaller.java`。32 位 JavaFX 来自该 JDK，产物为 `target/installers/Chat-<版本>-windows-x86.msi`。

macOS 使用 `--app-image` 生成的开发预览显示为 Chat Preview，使用单独的应用标识并关闭 OTA。

OTA 试装工作流生成两个版本，使用一次性密钥和本地 HTTPS 源测试安装、重开和离线账号登录。正式构建默认使用 `packaging/update-public-key.txt`，试装工作流通过 `CHAT_UPDATE_PUBLIC_KEY` 覆盖。发行私钥保存在仓库外。

发布时，将版本写入 `pom.xml` 并创建对应的 Git 标签和 GitHub Release 草稿。在该标签上手动运行 Desktop installers 工作流，构建、测试并将两个安装包附加到草稿。核对 `Chat-release-digests` 中的大小和 SHA-256 与 GitHub 草稿附件一致，再在本地签署清单。

```sh
java packaging/SignUpdate.java sign-digests 1.0.11 /path/to/release-digests.txt /path/to/chat-update.txt /path/to/keys/private.txt
```

将 `chat-update.txt` 上传到同一个草稿，再发布为最新正式版。Chat 1.0.6 起支持正式 OTA。现有 1.0.3 或用一次性密钥构建的 OTA 试装版需手动安装一次正式版。

## 运行在线服务端

服务端电脑需要 JDK 21、MySQL 和 SakuraLauncher。用 JVM 属性 `chat.db.config` 指向仓库外的配置文件，里面填写 `url`、`user`、`password`。MySQL 只监听本机或受保护的内网地址。为在线进程创建专用账号，在 Chat 的库上仅授予 `SELECT`、`INSERT`、`UPDATE`、`DELETE`。配置文件和密钥库只向服务端运行账号开放。

首次部署时，用有建表和修改表权限的迁移账号初始化。已有部署升级时，先停止在线服务并备份数据库，再执行同一个迁移命令。迁移命令使用独立的数据库配置文件：

```sh
java -Dchat.db.config=/path/to/db-migration.properties -cp 'target/chat-1.0.11.jar:target/dependency/*' \
  chat.server.ServerMain --init-db
```

迁移会扩宽密码列并保留旧账号。新注册和改密使用带独立随机盐的 Argon2id。旧密码在成功验证后自动重新哈希。部署新版后，旧服务端无法识别已升级的密码哈希，回滚前需考虑数据库备份和迁移后的数据。

设置 `CHAT_TLS_KEYSTORE_PASSWORD` 后，用低权限应用账号的配置启动：

```sh
java -Dchat.db.config=/path/to/db.properties -cp 'target/chat-1.0.11.jar:target/dependency/*' \
  chat.server.ServerMain --tls /path/to/online.p12
```

在线入口在 `127.0.0.1:6767` 监听 TLS。樱花隧道只配置这一条 TCP 转发，聊天和文件连接共用它。部署时核对服务端防火墙和隧道转发列表，MySQL 与管理端口不走公网隧道。若隧道提供接入限流、访问白名单或 DDoS 防护，在公网入口设置。普通 TCP 的离线服务仍由桌面端在回环地址启动，并使用本地令牌认证。

服务端默认最多同时接受 128 个连接，可通过 `-Dchat.server.maxConnections` 调整。在线未登录的聊天连接有 30 秒时限。登录、注册和改密分别有全局频率限制，密码验证同时最多处理 4 个请求。同一账号 1 分钟内最多尝试 5 次密码验证，成功后重置计数。通过隧道转发时，账号限流仍然有效。

### Windows 服务端管理器（Windows server manager）

在 Windows 上用 JDK 21 构建到独立目录，完成后双击 `packaging/StartServerManager.cmd`。

```powershell
mvn -B "-Dchat.build.directory=target/server-manager" package dependency:copy-dependencies "-DincludeScope=runtime"
```

打开「配置」后，选择现有数据库配置、PKCS12 密钥库和对应的单行密码文件。填写 WSL 发行版、云端地址、单个 Chat 隧道 ID，并选择 Windows 版 SakuraFrp 的 `frpc.exe` 和单行访问密钥文件。管理器只保存文件路径，启动时通过子进程环境传递密钥。请将配置和密钥文件留在仓库外的个人目录。

首次接管安排维护窗口。先停止手工启动的旧 Chat，同时在 SakuraLauncher 中停止对应的 Chat 隧道并关闭该隧道的自动启动，然后点「启动整套服务」。管理器只运行指定隧道。MySQL 使用所选 WSL 发行版里的 `mysql.service`，即使它已经运行，接管后也会随整套服务停止。停止顺序为隧道、Chat、MySQL，WSL 发行版保持运行。关窗前会要求确认，停服失败时窗口会保留。

在日志页切换 Chat、MySQL 或隧道并搜索。日志存放在 `%LOCALAPPDATA%/ChatServerManager/logs`，按日轮转并保留最近 7 天。MySQL 日志从切换到 MySQL 日志页或接管服务时开始同步，来源是系统日志和 Ubuntu 默认的 MySQL 错误日志。

## 本地开发

编译、测试和准备运行时依赖后，用以下命令打开客户端。Windows 上 classpath 分隔符为 `;`。

```sh
java --enable-native-access=ALL-UNNAMED -cp 'target/chat-1.0.11.jar:target/dependency/*' chat.launch.DesktopMain
```
