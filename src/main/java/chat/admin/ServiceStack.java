package chat.admin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class ServiceStack {
    enum Service {
        MYSQL("MySQL"), CHAT("Chat 服务端"), TUNNEL("樱花隧道");

        final String label;

        Service(String label) {
            this.label = label;
        }
    }

    interface Operations {
        void checkHandoff() throws IOException;
        boolean running(Service service) throws IOException;
        void start(Service service) throws IOException;
        void stop(Service service) throws IOException;
    }

    private final Operations operations;
    private volatile boolean claimed;

    ServiceStack(Operations operations) {
        this.operations = operations;
    }

    boolean claimed() {
        return claimed;
    }

    void start() throws IOException {
        operations.checkHandoff();
        var started = new ArrayList<Service>();
        try {
            for (Service service : Service.values()) {
                if (!operations.running(service)) {
                    started.add(service);
                    operations.start(service);
                }
            }
            claimed = true;
        } catch (IOException ex) {
            rollback(started.reversed(), ex);
            throw ex;
        }
    }

    void stop() throws IOException {
        if (!claimed) {
            return;
        }
        operations.checkHandoff();
        for (Service service : List.of(Service.values()).reversed()) {
            if (operations.running(service)) {
                operations.stop(service);
                if (operations.running(service)) {
                    throw new IOException(service.label + "仍在运行");
                }
            }
        }
        claimed = false;
    }

    void restart() throws IOException {
        stop();
        start();
    }

    private void rollback(List<Service> started, IOException startError) throws IOException {
        for (Service service : started) {
            try {
                operations.stop(service);
                if (operations.running(service)) {
                    throw new IOException(service.label + "仍在运行");
                }
            } catch (IOException rollbackError) {
                claimed = true;
                var failure = new IOException(startError.getMessage() + "。回滚时无法停止 "
                        + service.label + "。可以在窗口中重试停服。", startError);
                failure.addSuppressed(rollbackError);
                throw failure;
            }
        }
    }
}
