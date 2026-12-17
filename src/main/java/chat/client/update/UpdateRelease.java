package chat.client.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

record UpdateRelease(String version, long size, String sha256) {
    static final String MANIFEST = "chat-update.txt";
    static final int MANIFEST_LIMIT = 8192;
    private static final long MAX_PACKAGE = 512L * 1024 * 1024;
    private static final String VERSION = "(0|[1-9][0-9]{0,3})(\\.(0|[1-9][0-9]{0,3})){2}";

    static PublicKey publicKey(String encoded) throws GeneralSecurityException {
        return KeyFactory.getInstance("Ed25519")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
    }

    static UpdateRelease read(byte[] file, PublicKey key, boolean windows)
            throws IOException, GeneralSecurityException {
        try {
            List<String> envelope = new String(file, StandardCharsets.US_ASCII).lines().toList();
            if (envelope.size() != 2) {
                throw new IOException("更新清单格式错误");
            }
            byte[] message = Base64.getDecoder().decode(envelope.getFirst());
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(message);
            if (!verifier.verify(Base64.getDecoder().decode(envelope.getLast()))) {
                throw new IOException("更新清单签名无效");
            }
            List<String> lines = new String(message, StandardCharsets.US_ASCII).lines().toList();
            if (lines.size() != 4 || !"Chat update 1".equals(lines.getFirst())
                    || !lines.get(1).matches(VERSION)) {
                throw new IOException("更新清单格式错误");
            }
            UpdateRelease mac = asset(lines.get(1), "macos-arm64", lines.get(2));
            UpdateRelease win = asset(lines.get(1), "windows-x64", lines.get(3));
            return windows ? win : mac;
        } catch (IllegalArgumentException ex) {
            throw new IOException("更新清单格式错误", ex);
        }
    }

    private static UpdateRelease asset(String version, String platform, String line) throws IOException {
        String[] fields = line.split(" ", -1);
        if (fields.length != 3 || !platform.equals(fields[0]) || !fields[1].matches("[1-9][0-9]{0,8}")
                || !fields[2].matches("[0-9a-f]{64}")) {
            throw new IOException("更新文件信息无效");
        }
        long size = Long.parseLong(fields[1]);
        if (size > MAX_PACKAGE) {
            throw new IOException("更新文件过大");
        }
        return new UpdateRelease(version, size, fields[2]);
    }

    String assetName(boolean windows) {
        return "Chat-" + version + (windows ? ".msi" : ".dmg");
    }

    boolean newerThan(String installed) {
        return isNewerVersion(version, installed);
    }

    static boolean isNewerVersion(String target, String installed) {
        if (!target.matches(VERSION) || !installed.matches(VERSION)) {
            return false;
        }
        String[] candidate = target.split("\\.");
        String[] current = installed.split("\\.");
        for (int i = 0; i < candidate.length; i++) {
            int comparison = Integer.compare(Integer.parseInt(candidate[i]), Integer.parseInt(current[i]));
            if (comparison != 0) {
                return comparison > 0;
            }
        }
        return false;
    }
}
