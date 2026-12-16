import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

public final class SignUpdate {
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "keygen".equals(args[0])) {
            generate(Path.of(args[1]));
        } else if (args.length == 4 && "sign".equals(args[0])) {
            sign(args[1], Path.of(args[2]), Path.of(args[3]));
        } else {
            throw new IllegalArgumentException("SignUpdate keygen <新密钥目录> | sign <版本> <安装包目录> <私钥文件>");
        }
    }

    private static void generate(Path directory) throws Exception {
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectory(directory);
        }
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Files.writeString(directory.resolve("public.txt"), base64(keys.getPublic().getEncoded()) + "\n",
                CREATE_NEW, WRITE);
        Files.writeString(directory.resolve("private.txt"), base64(keys.getPrivate().getEncoded()) + "\n",
                CREATE_NEW, WRITE);
    }

    private static void sign(String version, Path installers, Path key) throws Exception {
        if (!version.matches("(0|[1-9][0-9]{0,3})(\\.(0|[1-9][0-9]{0,3})){2}")) {
            throw new IllegalArgumentException("安装包版本须为三段数字");
        }
        String name = "Chat-" + version;
        byte[] manifest = ("Chat update 1\n" + version + "\n"
                + entry("macos-arm64", installers.resolve(name + ".dmg"))
                + entry("windows-x64", installers.resolve(name + ".msi"))).getBytes(StandardCharsets.US_ASCII);
        var privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getDecoder().decode(Files.readString(key).strip())));
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(privateKey);
        signature.update(manifest);
        Files.writeString(installers.resolve("chat-update.txt"), base64(manifest) + "\n"
                + base64(signature.sign()) + "\n", CREATE_NEW, WRITE);
    }

    private static String entry(String platform, Path file) throws Exception {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        long size;
        try (var in = new DigestInputStream(Files.newInputStream(file), sha256)) {
            size = in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        if (size < 1 || size > 512L * 1024 * 1024) {
            throw new IllegalArgumentException("更新文件大小超出限制：" + file.getFileName());
        }
        return platform + " " + size + " " + HexFormat.of().formatHex(sha256.digest()) + "\n";
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
