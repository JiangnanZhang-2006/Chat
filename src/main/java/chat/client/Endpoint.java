package chat.client;

import chat.launch.LocalState;
import chat.protocol.Msg;
import chat.protocol.Wire;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;

public record Endpoint(String host, int port, boolean tls, String localToken) {
    private static final int TIMEOUT_MS = 2500;

    public static Endpoint online(String address) {
        if (address == null || address.isBlank()) {
            throw new IllegalArgumentException("请填写在线服务器地址");
        }
        URI uri = URI.create("chat://" + address.strip());
        if (uri.getHost() == null || uri.getUserInfo() != null || !uri.getRawPath().isEmpty()
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("在线地址须使用域名或 IP，端口可写在地址后");
        }
        return new Endpoint(uri.getHost(), uri.getPort() < 0 ? Wire.PORT : uri.getPort(), true, "");
    }

    static Endpoint offline(int port, String token) {
        return new Endpoint(LocalState.LOOPBACK, port, false, token);
    }

    public Socket open() throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(TIMEOUT_MS);
            if (tls) {
                SSLSocket secure = (SSLSocket) tlsContext().getSocketFactory().createSocket(socket, host, port, true);
                socket = secure;
                SSLParameters parameters = secure.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                secure.setSSLParameters(parameters);
                secure.startHandshake();
            }
            if (!localToken.isEmpty()) {
                Wire.send(socket.getOutputStream(), Msg.of("local_auth").put("token", localToken));
                expect(socket, "local_ready");
            }
            socket.setSoTimeout(0);
            return socket;
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            try {
                socket.close();
            } catch (IOException closeError) {
                ex.addSuppressed(closeError);
            }
            throw new IOException(ex);
        }
    }

    public void probe() throws IOException {
        try (Socket socket = open()) {
            socket.setSoTimeout(TIMEOUT_MS);
            Wire.send(socket.getOutputStream(), Msg.of("server_probe"));
            expect(socket, "server_ready");
        }
    }

    private static void expect(Socket socket, String type) throws IOException {
        Msg result = Wire.read(Wire.reader(socket.getInputStream()));
        if (result == null || !type.equals(result.type())) {
            throw new IOException("服务端响应不符合预期");
        }
    }

    private static SSLContext tlsContext() throws IOException, GeneralSecurityException {
        String customTrust = System.getProperty("chat.online.trust");
        try (var input = customTrust == null ? Endpoint.class.getResourceAsStream("/online-trust.pem")
                : Files.newInputStream(Path.of(customTrust))) {
            if (input == null) {
                return SSLContext.getDefault();
            }
            KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
            trust.load(null, null);
            int index = 0;
            for (var certificate : CertificateFactory.getInstance("X.509").generateCertificates(input)) {
                trust.setCertificateEntry("classroom-" + index++, certificate);
            }
            if (index == 0) {
                throw new GeneralSecurityException("在线信任证书为空");
            }
            TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            managers.init(trust);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context;
        }
    }
}
