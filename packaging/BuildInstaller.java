import java.io.IOException;
import java.lang.module.ModuleFinder;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.cert.CertificateFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarFile;
import javax.xml.xpath.XPathFactory;
import org.xml.sax.InputSource;

public class BuildInstaller {
    private static final String PRODUCT = "Chat";

    public static void main(String[] args) throws Exception {
        if (args.length > 1 || args.length == 1 && !"--app-image".equals(args[0])) {
            throw new IllegalArgumentException("用法：java packaging/BuildInstaller.java [--app-image]");
        }
        boolean appImage = args.length == 1;
        String version = System.getenv("CHAT_PACKAGE_VERSION");
        if (version == null) {
            try (var pom = Files.newInputStream(Path.of("pom.xml"))) {
                version = XPathFactory.newInstance().newXPath()
                        .evaluate("/*[local-name()='project']/*[local-name()='properties']/*[local-name()='revision']",
                                new InputSource(pom)).strip();
            }
        }
        if (!version.matches("(0|[1-9][0-9]{0,3})(\\.(0|[1-9][0-9]{0,3})){2}")) {
            throw new IllegalArgumentException("安装包版本须为三段数字");
        }
        String jarName = "chat-" + version + ".jar";
        Path releaseKey = Path.of("packaging", "update-public-key.txt");
        String updateKey = System.getenv("CHAT_UPDATE_PUBLIC_KEY");
        if (updateKey == null) {
            updateKey = Files.readString(releaseKey);
        }
        updateKey = updateKey.strip();
        if (!updateKey.isEmpty()) {
            KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(updateKey)));
        }
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch");
        boolean windowsX86 = os.startsWith("windows") && "x86".equals(arch);
        boolean windows = windowsX86 || os.startsWith("windows") && ("amd64".equals(arch) || "x86_64".equals(arch));
        if (!windows && !(os.startsWith("mac") && "aarch64".equals(arch))) {
            throw new IllegalArgumentException("请使用 Windows x64、Windows x86 或 Apple 芯片 Mac 的本机 JDK");
        }
        if (windowsX86 && ModuleFinder.ofSystem().find("javafx.controls").isEmpty()) {
            throw new IllegalArgumentException("Windows x86 打包需要自带 JavaFX 的 Liberica JDK 21 Full");
        }
        boolean macPreview = appImage && !windows;
        String packageName = windowsX86 ? PRODUCT + " x86" : macPreview ? PRODUCT + " Preview" : PRODUCT;
        String endpoint = System.getenv().getOrDefault("CHAT_ONLINE_ENDPOINT", "").strip();
        if (!endpoint.isEmpty()) {
            if (!endpoint.matches("[a-zA-Z0-9.-]+:[0-9]{1,5}")) {
                throw new IllegalArgumentException("CHAT_ONLINE_ENDPOINT 须为域名:端口");
            }
            int port = Integer.parseInt(endpoint.substring(endpoint.lastIndexOf(':') + 1));
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("在线端口须介于 1 和 65535");
            }
        }

        Path target = Path.of("target").toAbsolutePath();
        Path icon = Path.of("packaging", "icons", windows ? "Chat.ico" : "Chat.icns").toAbsolutePath();
        Path dependencies = target.resolve("dependency");
        Path staging = Files.createTempDirectory(target, "installer-input-");
        Path wixResources = staging.resolveSibling(staging.getFileName() + "-wix");
        Path application = staging.resolve(jarName);
        Path output = target.resolve(appImage ? "app-images" : "installers");
        Files.createDirectories(output);
        try {
            Files.copy(target.resolve(jarName), application);
            if (!windows) {
                Path include = Path.of(System.getProperty("java.home"), "include");
                run(List.of("xcrun", "--sdk", "macosx", "clang", "-dynamiclib", "-fobjc-arc",
                        "-mmacosx-version-min=11.0", "-framework", "AppKit",
                        "-I" + include, "-I" + include.resolve("darwin"),
                        "packaging/macos/ReopenHandler.m", "-o", staging.resolve("libchat-reopen.dylib").toString()));
            }
            try (var files = Files.list(dependencies)) {
                List<Path> jars = files.filter(path -> path.toString().endsWith(".jar")).toList();
                String nativeSuffix = windows ? "-win.jar" : "-mac-aarch64.jar";
                if (!windowsX86) {
                    for (String module : List.of("base", "graphics", "controls")) {
                        if (jars.stream().noneMatch(path -> path.getFileName().toString().startsWith("javafx-" + module + "-")
                                && path.getFileName().toString().endsWith(nativeSuffix))) {
                            throw new IOException("缺少本机 JavaFX 模块：" + module + nativeSuffix);
                        }
                    }
                }
                for (Path jar : jars) {
                    if (windowsX86 && jar.getFileName().toString().startsWith("javafx-")) {
                        continue;
                    }
                    Files.copy(jar, staging.resolve(jar.getFileName()));
                }
            }
            String trustFile = System.getenv("CHAT_ONLINE_TRUST_PEM");
            if (trustFile != null && !trustFile.isBlank()) {
                addTrust(application, Path.of(trustFile), windows);
            }
            List<String> command = new ArrayList<>(List.of(tool("jpackage", windows),
                    "--type", appImage ? "app-image" : windows ? "msi" : "dmg",
                    "--name", packageName, "--app-version", version, "--verbose",
                    "--icon", icon.toString(),
                    "--input", staging.toString(), "--dest", output.toString(),
                    "--main-jar", jarName, "--main-class", "chat.launch.DesktopMain",
                    "--add-modules", "java.se,jdk.crypto.ec,jdk.unsupported,jdk.zipfs"
                            + (windowsX86 ? ",javafx.controls" : ""),
                    "--jlink-options", "--strip-debug --no-header-files --no-man-pages",
                    "--java-options", "--enable-native-access=ALL-UNNAMED"));
            if (!endpoint.isEmpty()) {
                command.addAll(List.of("--java-options", "-Dchat.online.endpoint=" + endpoint));
            }
            if (windowsX86) {
                command.addAll(List.of("--java-options", "--add-modules=javafx.controls"));
            }
            if (!windowsX86 && !macPreview && !updateKey.isEmpty()) {
                command.addAll(List.of("--java-options", "-Dchat.update.version=" + version,
                        "--java-options", "-Dchat.update.key=" + updateKey));
            }
            if (windows && !appImage) {
                command.addAll(List.of("--win-per-user-install", "--win-menu", "--win-shortcut",
                        "--win-upgrade-uuid", windowsX86 ? "aa997710-d19e-4ad3-a426-d5b53afca35a"
                                : "00cedb18-d723-48d9-a1c0-ef70a902bc73"));
                if (windowsX86) {
                    // Liberica's default WiX template can declare an x64 MSI even on an x86 JDK.
                    Path template = Path.of(URI.create("jrt:/jdk.jpackage/jdk/jpackage/internal/resources/main.wxs"));
                    String wix = Files.readString(template).replace("Platform=\"x64\"", "Platform=\"x86\"");
                    wix = configureWindowsX86Installer(wix);
                    Files.createDirectory(wixResources);
                    Files.writeString(wixResources.resolve("main.wxs"), wix);
                    command.addAll(List.of("--resource-dir", wixResources.toString()));
                }
            }
            if (!windows) {
                command.addAll(List.of("--mac-package-identifier",
                        macPreview ? "io.github.jiangnanzhang.chat.preview" : "io.github.jiangnanzhang.chat"));
            }
            run(command);
            if (windowsX86 && !appImage) {
                Files.move(output.resolve(packageName + "-" + version + ".msi"),
                        output.resolve(PRODUCT + "-" + version + "-windows-x86.msi"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(wixResources.resolve("main.wxs"));
            Files.deleteIfExists(wixResources);
            try (var files = Files.list(staging)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(staging);
        }
        System.out.println("产物目录 " + output);
    }

    private static String configureWindowsX86Installer(String wix) throws IOException {
        String earlyRemoval = "<RemoveExistingProducts Before=\"CostInitialize\"/>";
        String jpackageSearch = "<Custom Action=\"JpFindRelatedProducts\" After=\"FindRelatedProducts\"/>";
        if (!wix.contains("</Product>") || !wix.contains("<InstallUISequence>")
                || !wix.contains("<InstallExecuteSequence>") || !wix.contains(earlyRemoval)
                || !wix.contains(jpackageSearch)) {
            throw new IOException("无法配置 Windows x86 安装程序的 WiX 模板");
        }
        // KB2999226 supplies 10.0.10240.16390. MSI also compares languages at an exact version match,
        // so use the preceding revision to accept the update regardless of the files' language.
        String prerequisite = """
                <Property Id="CHAT_UCRT" Secure="yes">
                  <DirectorySearch Id="ChatSystemUcrt" Path="[SystemFolder]" Depth="0">
                    <FileSearch Name="ucrtbase.dll" MinVersion="10.0.10240.16389"/>
                  </DirectorySearch>
                </Property>
                <Property Id="CHAT_UCRT_API" Secure="yes">
                  <DirectorySearch Id="ChatSystemUcrtApi" Path="[SystemFolder]" Depth="0">
                    <FileSearch Name="api-ms-win-crt-runtime-l1-1-0.dll" MinVersion="10.0.10240.16389"/>
                  </DirectorySearch>
                </Property>
                <Condition Message="Chat requires the Universal C Runtime on Windows 7. Download the 32-bit KB2999226 update from https://www.microsoft.com/download/details.aspx?id=49077, install it, restart Windows, and run this installer again.">
                  Installed OR NOT (VersionNT = 601 AND MsiNTProductType = 1) OR (CHAT_UCRT AND CHAT_UCRT_API)
                </Condition>
                """;
        // On Windows 7 the JDK helper clears the old product found by MSI's standard action.
        // Keep that match and remove the old product inside the installation transaction.
        return wix.replace("</Product>", prerequisite + "</Product>")
                .replace(jpackageSearch, """
                        <Custom Action="JpFindRelatedProducts" After="FindRelatedProducts">
                          NOT (VersionNT = 601 AND MsiNTProductType = 1)
                        </Custom>""")
                .replace(earlyRemoval, "<RemoveExistingProducts After=\"InstallInitialize\"/>")
                .replace("<InstallUISequence>", "<InstallUISequence>\n      <AppSearch Before=\"LaunchConditions\"/>")
                .replace("<InstallExecuteSequence>",
                        "<InstallExecuteSequence>\n      <AppSearch Before=\"LaunchConditions\"/>");
    }

    private static void addTrust(Path application, Path trustFile, boolean windows) throws Exception {
        String pem = Files.readString(trustFile);
        if (pem.contains("PRIVATE KEY")) {
            throw new IllegalArgumentException("安装包只接收公开证书");
        }
        try (var input = Files.newInputStream(trustFile)) {
            if (CertificateFactory.getInstance("X.509").generateCertificates(input).isEmpty()) {
                throw new IllegalArgumentException("公开证书文件为空");
            }
        }
        Path certificate = application.getParent().resolve("online-trust.pem");
        try {
            Files.copy(trustFile, certificate);
            run(List.of(tool("jar", windows), "--update", "--file", application.toString(),
                    "-C", certificate.getParent().toString(), certificate.getFileName().toString()));
            try (JarFile jar = new JarFile(application.toFile())) {
                if (jar.getEntry(certificate.getFileName().toString()) == null) {
                    throw new IOException("公开证书未写入安装包");
                }
            }
        } finally {
            Files.deleteIfExists(certificate);
        }
    }

    private static String tool(String name, boolean windows) {
        return Path.of(System.getProperty("java.home"), "bin", name + (windows ? ".exe" : "")).toString();
    }

    private static void run(List<String> command) throws Exception {
        int exit = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (exit != 0) {
            throw new IOException(Path.of(command.getFirst()).getFileName() + " 退出状态 " + exit);
        }
    }
}
