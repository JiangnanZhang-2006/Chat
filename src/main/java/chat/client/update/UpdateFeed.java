package chat.client.update;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

final class UpdateFeed {
    private static final String GITHUB = "https://github.com/JiangnanZhang-2006/Chat";
    private static final String MIRRORS = "https://gh-proxy.com/,https://gh.monlor.com/,"
            + "https://gh.996986.xyz/,https://ghfast.top/";
    private final String repository;
    private final List<String> prefixes;
    private final PublicKey key;
    private final boolean windows;

    static UpdateFeed configured(PublicKey key, boolean windows) {
        String repository = System.getProperty("chat.update.repository", GITHUB);
        String mirrors = System.getenv().getOrDefault("CHAT_UPDATE_MIRRORS", MIRRORS);
        // A custom repository is useful for a signed test feed. Never send it to the public mirrors.
        return new UpdateFeed(repository, GITHUB.equals(repository) ? mirrors : "", key, windows);
    }

    UpdateFeed(String repository, String mirrors, PublicKey key, boolean windows) {
        this.repository = https(URI.create(repository)).toString().replaceFirst("/+$", "");
        this.key = key;
        this.windows = windows;
        List<String> sources = new ArrayList<>();
        sources.add("");
        for (String mirror : mirrors.split(",")) {
            if (!mirror.isBlank() && sources.size() < 9) {
                URI uri = https(URI.create(mirror.strip()));
                if (!uri.getRawPath().matches("/?") || uri.getRawQuery() != null) {
                    throw new IllegalArgumentException("镜像地址须为 HTTPS 站点");
                }
                sources.add(uri.toString().replaceFirst("/?$", "/"));
            }
        }
        prefixes = List.copyOf(sources);
    }

    UpdateRelease check(String installed) throws IOException {
        UpdateRelease release = fetch("/releases/latest/download/" + UpdateRelease.MANIFEST, in -> {
            byte[] file = in.readNBytes(UpdateRelease.MANIFEST_LIMIT + 1);
            if (file.length > UpdateRelease.MANIFEST_LIMIT) {
                throw new IOException("更新清单过大");
            }
            return UpdateRelease.read(file, key, windows);
        });
        return release.newerThan(installed) ? release : null;
    }

    void download(UpdateRelease release, Path destination) throws IOException {
        fetch("/releases/download/v" + release.version() + "/" + release.assetName(windows), in -> {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var out = new DigestOutputStream(Files.newOutputStream(destination), digest)) {
                byte[] buffer = new byte[64 * 1024];
                long received = 0;
                int count;
                while ((count = in.read(buffer)) >= 0) {
                    received += count;
                    if (received > release.size()) {
                        throw new IOException("更新包大小不符");
                    }
                    out.write(buffer, 0, count);
                }
                if (received != release.size() || !HexFormat.of().formatHex(digest.digest()).equals(release.sha256())) {
                    throw new IOException("更新包校验失败");
                }
            }
            return destination;
        });
    }

    private <T> T fetch(String path, Reader<T> reader) throws IOException {
        IOException unavailable = new IOException("无法从更新源获取有效文件");
        for (String prefix : prefixes) {
            try {
                return read(URI.create(prefix + repository + path), reader);
            } catch (IOException | GeneralSecurityException | IllegalArgumentException ex) {
                unavailable.addSuppressed(ex);
            }
        }
        throw unavailable;
    }

    private static <T> T read(URI url, Reader<T> reader) throws IOException, GeneralSecurityException {
        for (int redirects = 0; redirects < 7; redirects++) {
            var connection = (HttpURLConnection) https(url).toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("User-Agent", "Chat-Updater");
            try {
                int status = connection.getResponseCode();
                if (status == 200) {
                    try (var stream = connection.getInputStream()) {
                        return reader.read(stream);
                    }
                }
                String location = connection.getHeaderField("Location");
                if (location == null || !List.of(301, 302, 303, 307, 308).contains(status)) {
                    throw new IOException("更新源返回 HTTP " + status);
                }
                url = url.resolve(location);
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("更新地址重定向次数过多");
    }

    private static URI https(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("更新地址须使用 HTTPS");
        }
        return uri;
    }

    private interface Reader<T> {
        T read(InputStream input) throws IOException, GeneralSecurityException;
    }
}
