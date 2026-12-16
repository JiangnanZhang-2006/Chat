# Chat

[正式安装包](https://github.com/JiangnanZhang-2006/Chat/releases/latest)覆盖 Windows x64 和 Apple 芯片 Mac。安装包带 Java 运行时、JavaFX、本地服务端和 H2。

- 在线模式默认连接 `frp-shy.com:57439`，通过 TLS 验证服务端身份。在线账号和记录保存在服务端的 MySQL。
- 在线连接失败时首页显示原因，自动进入离线模式。也可以在首页手动切换。离线服务使用本机回环地址，两份客户端可以同时用不同的本地账号聊天。离线数据独立保存在用户的应用数据目录，应用退出后记录仍在。macOS 的数据目录为 `~/Library/Application Support/Chat`，Windows 为 `%APPDATA%/Chat`。
- 更新清单带 Chat 的发行签名。安装包尚未使用 Apple Developer ID 或 Windows 代码签名证书，系统可能提示来源验证或受组织安装策略限制。

macOS 上，Chat 在后台时点击图标会切回原窗口，已在前台时再点一次会新建登录窗口。Windows 上再次打开桌面快捷方式会新建登录窗口。每个窗口都能使用不同的在线或离线账号，关闭窗口只结束该窗口的会话。所有离线窗口共用本机的服务端和数据库。

## 应用内更新

从支持 OTA 的安装包启动后，Chat 会在后台检查正式版。发现新版时，可以选择「更新并重启」或「稍后」。下载期间可以继续聊天，安装前需要关闭其他 Chat 窗口。安装保留离线数据，完成后会打开一个新的登录窗口。macOS 上请先把 Chat 拖到「应用程序」或其他可写位置再运行。

macOS 上，从「应用程序」启动 Chat 会弹出已安装版本及更早版本的闲置 Chat 安装镜像，避免镜像里的应用出现在搜索结果中。

登录后，也可以在左下角账号菜单选择「检查更新」。

更新默认先访问 GitHub Releases，再尝试 `gh-proxy.com`、`gh.monlor.com`、`gh.996986.xyz`、`ghfast.top`。可用环境变量 `CHAT_UPDATE_MIRRORS` 按逗号分隔配置备用 HTTPS 站点，设为空字符串时只走直连。所有源都使用同一签名清单，安装前会验证 Ed25519 签名及安装包大小和 SHA-256。

## 构建试装包

在目标系统上使用同架构 JDK 21、Maven。macOS 构建机需要可用的 Xcode 命令行工具；Windows 构建机另外需要 WiX 3。参见 [jpackage 文档](https://docs.oracle.com/en/java/javase/21/jpackage/packaging-overview.html)。

```text
mvn -B clean package dependency:copy-dependencies "-DincludeScope=runtime"
java packaging/BuildInstaller.java
```

产物在 `target/installers`。可通过环境变量 `CHAT_ONLINE_ENDPOINT` 覆盖默认的 `域名:端口`，通过 `CHAT_ONLINE_TRUST_PEM` 提供对应的公开信任证书文件。证书名称必须匹配实际域名。构建接受公开证书，服务端的密钥库和密码由部署者单独保管。项目内的公开证书用于当前默认服务端。

macOS 使用 `--app-image` 生成的开发预览显示为 Chat Preview，使用单独的应用标识并关闭 OTA。

OTA 试装工作流生成两个版本，使用一次性密钥和本地 HTTPS 源测试安装、重开和离线账号登录。正式构建默认使用 `packaging/update-public-key.txt`，试装工作流通过 `CHAT_UPDATE_PUBLIC_KEY` 覆盖。发行私钥保存在仓库外。

发布时，将版本写入 `pom.xml` 并创建对应的 Git 标签和 GitHub Release 草稿。在该标签上手动运行 Desktop installers 工作流，构建、测试并将两个安装包附加到草稿。核对 `Chat-release-digests` 中的大小和 SHA-256 与 GitHub 草稿附件一致，再在本地签署清单。

```sh
java packaging/SignUpdate.java sign-digests 1.0.7 /path/to/release-digests.txt /path/to/chat-update.txt /path/to/keys/private.txt
```

将 `chat-update.txt` 上传到同一个草稿，再发布为最新正式版。Chat 1.0.6 起支持正式 OTA。现有 1.0.3 或用一次性密钥构建的 OTA 试装版需手动安装一次正式版。

## 运行在线服务端

服务端电脑需要 JDK 21、MySQL 和 SakuraLauncher。配置 MySQL 连接时可通过 JVM 属性 `chat.db.config` 指向仓库外的配置文件，默认设置位于 `src/main/resources/db.properties`。数据库为 `QQ` 时可在首次运行创建缺失的表。

在 macOS 从源码构建后启动服务端：

```sh
java -Dchat.db.config=/path/to/db.properties -cp 'target/chat-1.0.7.jar:target/dependency/*' \
  chat.server.ServerMain --tls /path/to/online.p12
```

进程运行前设置环境变量 `CHAT_TLS_KEYSTORE_PASSWORD`。该模式在 `127.0.0.1:6767` 监听 TLS。樱花隧道使用 TCP 转发到这个地址，本地和远程各用一个端口即可，聊天和文件连接共用它。公开地址写入客户端，密钥库留在服务端电脑。未带 `--tls` 的开发启动方式延续原有的普通 TCP 行为，公网环境使用 TLS 模式。

## 本地开发

编译、测试和准备运行时依赖后，用以下命令打开客户端。Windows 上 classpath 分隔符为 `;`。

```sh
java --enable-native-access=ALL-UNNAMED -cp 'target/chat-1.0.7.jar:target/dependency/*' chat.launch.DesktopMain
```
