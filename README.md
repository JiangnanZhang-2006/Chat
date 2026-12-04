Java课结课作业
编译
```bash
mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
```
启动服务端
```bash
java -cp "target/classes:$(cat target/cp.txt)" qq.server.ServerMain

```
启动客户端
```bash
java -cp "target/classes:$(cat target/cp.txt)" qq.client.ClientApp
```
