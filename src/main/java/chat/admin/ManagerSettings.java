package chat.admin;

import chat.client.Endpoint;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

record ManagerSettings(String distribution, String database, String keystore, String keystorePasswordFile,
                       String frpc, String tunnelId, String tokenFile, String cloudAddress) {
    static ManagerSettings load(Path file) throws IOException {
        var values = new Properties();
        if (Files.exists(file)) {
            try (var input = Files.newInputStream(file)) {
                values.load(input);
            }
        }
        return new ManagerSettings(values.getProperty("distribution", "Ubuntu"),
                values.getProperty("database", ""), values.getProperty("keystore", ""),
                values.getProperty("keystorePasswordFile", ""), values.getProperty("frpc", ""),
                values.getProperty("tunnelId", ""), values.getProperty("tokenFile", ""),
                values.getProperty("cloudAddress", "frp-shy.com:57439"));
    }

    void validate() throws IOException {
        if (!distribution.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} _.()-]{0,63}")) {
            throw new IOException("请填写 WSL 发行版名称");
        }
        if (!tunnelId.matches("[1-9][0-9]{0,18}")) {
            throw new IOException("请填写 Chat 的单个樱花隧道 ID");
        }
        requireFile(database, "数据库配置");
        requireFile(keystore, "TLS 密钥库");
        requireFile(keystorePasswordFile, "TLS 密钥库密码文件");
        requireFile(tokenFile, "樱花访问密钥文件");
        requireFile(frpc, "frpc.exe");
        if (!frpc.toLowerCase(java.util.Locale.ROOT).endsWith(".exe")) {
            throw new IOException("请选择 Windows 版 frpc 可执行文件");
        }
        try {
            Endpoint.online(cloudAddress);
        } catch (IllegalArgumentException ex) {
            throw new IOException("云端检测地址格式有误");
        }
    }

    private static void requireFile(String value, String name) throws IOException {
        if (value.isBlank() || !Path.of(value).isAbsolute() || !Files.isRegularFile(Path.of(value))) {
            throw new IOException("请选择有效的" + name + "路径");
        }
    }

    void save(Path file) throws IOException {
        var values = new Properties();
        values.setProperty("distribution", distribution);
        values.setProperty("database", database);
        values.setProperty("keystore", keystore);
        values.setProperty("keystorePasswordFile", keystorePasswordFile);
        values.setProperty("frpc", frpc);
        values.setProperty("tunnelId", tunnelId);
        values.setProperty("tokenFile", tokenFile);
        values.setProperty("cloudAddress", cloudAddress);
        Path pending = Files.createTempFile(file.getParent(), "settings-", ".tmp");
        try {
            try (var output = Files.newOutputStream(pending)) {
                values.store(output, "Chat Server Manager");
            }
            Files.move(pending, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
