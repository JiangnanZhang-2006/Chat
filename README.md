Java课结课作业

需要 JDK 21 或更新版本、Maven，以及本机 MySQL。连接写在 `src/main/resources/db.properties`，默认是 `127.0.0.1:3306`，用户 `root`，密码为空。库 `QQ` 不存在时服务器会自动创建。

在项目目录编译：

```bash
mvn -q -DskipTests compile dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/cp.txt
```

先启动服务端，它监听 6767。再另开一个终端启动客户端。首页里的服务器地址默认是 `127.0.0.1`。

启动服务端

```bash
java -cp "target/classes:$(cat target/cp.txt)" qq.server.ServerMain
```

启动客户端

```bash
java --enable-native-access=ALL-UNNAMED -cp "target/classes:$(cat target/cp.txt)" qq.client.ClientApp
```
