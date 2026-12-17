package chat.client;

import chat.protocol.Msg;
import chat.protocol.Wire;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ClientSessionTest {
    @Test
    void onlySuccessfulLoginKeepsTheConnectionBetweenRequests() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException alreadyStarted) {
            // JavaFX is shared with the view tests.
        }
        var events = new LinkedBlockingQueue<String>();
        var listener = (ClientListener) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ClientListener.class}, (proxy, method, args) -> {
                    events.add(method.getName());
                    return null;
                });
        var session = new ClientSession(listener);
        try (ServerSocket server = new ServerSocket(0, 3, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            var endpoint = new Endpoint("127.0.0.1", server.getLocalPort(), false, "");
            session.register(endpoint, "Bob", "trial");
            try (var client = server.accept()) {
                client.setSoTimeout(3000);
                assertEquals("register", Wire.read(Wire.reader(client.getInputStream())).type());
                Wire.send(client.getOutputStream(), Msg.of("register_result").put("ok", true));
                assertEquals("onRegisterOk", events.poll(3, TimeUnit.SECONDS));
                assertEquals(-1, client.getInputStream().read());
            }
            session.login(endpoint, "Bob", "typo");
            try (var client = server.accept()) {
                client.setSoTimeout(3000);
                assertEquals("login", Wire.read(Wire.reader(client.getInputStream())).type());
                Wire.send(client.getOutputStream(), Msg.of("login_result").put("ok", false));
                assertEquals("onFailed", events.poll(3, TimeUnit.SECONDS));
                assertEquals(-1, client.getInputStream().read());
            }
            session.login(endpoint, "Bob", "trial");
            try (var client = server.accept()) {
                client.setSoTimeout(3000);
                var reader = Wire.reader(client.getInputStream());
                assertEquals("login", Wire.read(reader).type());
                Wire.send(client.getOutputStream(), Msg.of("login_result").put("ok", true).put("username", "Bob"));
                assertEquals("onSnapshot", events.poll(3, TimeUnit.SECONDS));
                session.refresh("");
                assertEquals("refresh", Wire.read(reader).type());
            }
        } finally {
            session.close();
        }
    }
}
