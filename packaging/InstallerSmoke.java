import chat.client.Endpoint;
import chat.client.OfflineService;
import chat.protocol.Msg;
import chat.protocol.Wire;

import java.util.Arrays;

public class InstallerSmoke {
    public static void main(String[] args) throws Exception {
        try {
            Endpoint local = OfflineService.connect();
            if (!local.equals(OfflineService.connect())) {
                throw new AssertionError("未复用同一个离线服务");
            }
            try (var socket = local.open()) {
                socket.setSoTimeout(5000);
                var reader = Wire.reader(socket.getInputStream());
                var output = socket.getOutputStream();
                Msg account = Msg.of("register").put("username", "installer-test").put("password", "trial-only");
                Wire.send(output, account);
                if (!Wire.read(reader).bool("ok")) {
                    throw new AssertionError("安装包的离线注册失败");
                }
                Wire.send(output, account.put("type", "login"));
                if (!Wire.read(reader).bool("ok")) {
                    throw new AssertionError("安装包的离线登录失败");
                }
            }
            System.out.println("包内 Java 成功启动并复用离线服务，注册和登录通过");
        } finally {
            ProcessHandle.current().children()
                    .filter(child -> child.info().arguments().stream()
                            .flatMap(Arrays::stream).anyMatch("chat.server.LocalServer"::equals))
                    .forEach(ProcessHandle::destroy);
        }
    }
}
