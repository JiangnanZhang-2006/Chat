# Chat

课堂试装包覆盖 Windows x64 和 Apple 芯片 Mac。安装包带 Java 运行时、JavaFX、本地服务端和 H2。

- 在线模式默认连接 `frp-shy.com:57439`，通过 TLS 验证服务端身份。在线账号和记录保存在服务端的 MySQL。
- 在线连接失败时首页显示原因，自动进入离线模式。也可以在首页手动切换。离线服务使用本机回环地址，两份客户端可以同时用不同的本地账号聊天。离线数据独立保存在用户的应用数据目录，应用退出后记录仍在。macOS 的数据目录为 `~/Library/Application Support/Chat`，Windows 为 `%APPDATA%/Chat`。
- 试装包没有正式分发签名。macOS 和 Windows 可能提示来源验证或受组织安装策略限制。

macOS 上，Chat 在后台时点击图标会切回原窗口，已在前台时再点一次会新建登录窗口。Windows 上再次打开桌面快捷方式会新建登录窗口。每个窗口都能使用不同的在线或离线账号，关闭窗口只结束该窗口的会话。所有离线窗口共用本机的服务端和数据库。

## 构建试装包

在目标系统上使用同架构 JDK 21、Maven。macOS 构建机需要可用的 Xcode 命令行工具；Windows 构建机另外需要 WiX 3。参见 [jpackage 文档](https://docs.oracle.com/en/java/javase/21/jpackage/packaging-overview.html)。

```text
mvn -B clean package dependency:copy-dependencies "-DincludeScope=runtime"
java packaging/BuildInstaller.java
```

产物在 `target/installers`。可通过环境变量 `CHAT_ONLINE_ENDPOINT` 覆盖默认的 `域名:端口`，通过 `CHAT_ONLINE_TRUST_PEM` 提供对应的公开信任证书文件。证书名称必须匹配实际域名。构建接受公开证书，服务端的密钥库和密码由部署者单独保管。项目内的公开证书用于当前默认服务端。

## 运行在线服务端

服务端电脑需要 JDK 21、MySQL 和 SakuraLauncher。配置 MySQL 连接时可通过 JVM 属性 `chat.db.config` 指向仓库外的配置文件，默认设置位于 `src/main/resources/db.properties`。数据库为 `QQ` 时可在首次运行创建缺失的表。

在 macOS 从源码构建后启动服务端：

```sh
java -Dchat.db.config=/path/to/db.properties -cp 'target/chat-1.0.3.jar:target/dependency/*' \
  chat.server.ServerMain --tls /path/to/online.p12
```

进程运行前设置环境变量 `CHAT_TLS_KEYSTORE_PASSWORD`。该模式在 `127.0.0.1:6767` 监听 TLS。樱花隧道使用 TCP 转发到这个地址，本地和远程各用一个端口即可，聊天和文件连接共用它。公开地址写入客户端，密钥库留在服务端电脑。未带 `--tls` 的开发启动方式延续原有的普通 TCP 行为，公网环境使用 TLS 模式。

## 本地开发

编译、测试和准备运行时依赖后，用以下命令打开客户端。Windows 上 classpath 分隔符为 `;`。

```sh
java --enable-native-access=ALL-UNNAMED -cp 'target/chat-1.0.3.jar:target/dependency/*' chat.launch.DesktopMain
```
