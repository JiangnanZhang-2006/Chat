package chat.admin;

import chat.admin.ServiceStack.Service;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static chat.admin.ServiceStack.Service.*;
import static org.junit.jupiter.api.Assertions.*;

class ServiceStackTest {
    @Test
    void startsInDependencyOrderAndStopsInReverseIncludingPreexistingMysql() throws Exception {
        var operations = new Fixture();
        operations.running.add(MYSQL);
        var stack = new ServiceStack(operations);
        stack.start();
        assertTrue(stack.claimed());
        stack.stop();
        assertEquals(List.of("start CHAT", "start TUNNEL", "stop TUNNEL", "stop CHAT", "stop MYSQL"),
                operations.events);
        assertTrue(operations.running.isEmpty());
        assertFalse(stack.claimed());
    }

    @Test
    void failedStartRollsBackOnlyThisAttemptsComponents() {
        var operations = new Fixture();
        operations.running.add(MYSQL);
        operations.failStart = TUNNEL;
        var stack = new ServiceStack(operations);
        assertThrows(IOException.class, stack::start);
        assertEquals(List.of("start CHAT", "start TUNNEL", "stop TUNNEL", "stop CHAT"), operations.events);
        assertEquals(EnumSet.of(MYSQL), operations.running);
        assertFalse(stack.claimed());
    }

    @Test
    void uncheckedStartupErrorAlsoRollsBack() {
        var operations = new Fixture();
        operations.invalidStart = TUNNEL;
        var stack = new ServiceStack(operations);
        assertThrows(IllegalArgumentException.class, stack::start);
        assertTrue(operations.running.isEmpty());
        assertFalse(stack.claimed());
    }

    @Test
    void retryingFailedRollbackDoesNotClaimPreexistingMysql() throws Exception {
        var operations = new Fixture();
        operations.running.add(MYSQL);
        operations.failStart = TUNNEL;
        operations.failStop = CHAT;
        var stack = new ServiceStack(operations);
        assertThrows(IOException.class, stack::start);
        assertTrue(stack.claimed());
        assertEquals(List.of(CHAT), stack.stopOrder());
        operations.failStop = null;
        stack.stop();
        assertEquals(EnumSet.of(MYSQL), operations.running);
        assertFalse(stack.claimed());
    }

    @Test
    void failedStopKeepsDependenciesAndCanBeRetried() throws Exception {
        var operations = new Fixture();
        var stack = new ServiceStack(operations);
        stack.start();
        operations.failStop = CHAT;
        assertThrows(IOException.class, stack::stop);
        assertTrue(stack.claimed());
        assertEquals(List.of(CHAT, MYSQL), stack.stopOrder());
        assertEquals(EnumSet.of(CHAT, MYSQL), operations.running);
        operations.failStop = null;
        stack.stop();
        assertTrue(operations.running.isEmpty());
        assertFalse(stack.claimed());
    }

    @Test
    void rejectsAnExternalOwnerBeforeChangingServices() {
        var operations = new Fixture();
        operations.external = true;
        assertThrows(IOException.class, new ServiceStack(operations)::start);
        assertTrue(operations.events.isEmpty());
    }

    private static final class Fixture implements ServiceStack.Operations {
        final EnumSet<Service> running = EnumSet.noneOf(Service.class);
        final List<String> events = new ArrayList<>();
        Service failStart;
        Service invalidStart;
        Service failStop;
        boolean external;

        @Override
        public void checkHandoff() throws IOException {
            if (external) { throw new IOException("External service"); }
        }

        @Override
        public boolean running(Service service) {
            return running.contains(service);
        }

        @Override
        public void start(Service service) throws IOException {
            events.add("start " + service);
            running.add(service);
            if (service == invalidStart) { throw new IllegalArgumentException("Invalid environment variable"); }
            if (service == failStart) { throw new IOException("Startup failed"); }
        }

        @Override
        public void stop(Service service) throws IOException {
            events.add("stop " + service);
            if (service == failStop) { throw new IOException("Shutdown failed"); }
            running.remove(service);
        }
    }
}
