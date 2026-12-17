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
    private volatile List<Service> stopOrder = List.of();

    ServiceStack(Operations operations) {
        this.operations = operations;
    }

    boolean claimed() {
        return !stopOrder.isEmpty();
    }

    List<Service> stopOrder() {
        return stopOrder;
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
            stopOrder = List.of(Service.values()).reversed();
        } catch (IOException | RuntimeException ex) {
            rollback(started.reversed(), ex);
            throw ex;
        }
    }

    void stop() throws IOException {
        if (!claimed()) {
            return;
        }
        operations.checkHandoff();
        while (!stopOrder.isEmpty()) {
            Service service = stopOrder.getFirst();
            if (operations.running(service)) {
                operations.stop(service);
                if (operations.running(service)) {
                    throw new IOException(service.label + "仍在运行");
                }
            }
            stopOrder = stopOrder.subList(1, stopOrder.size());
        }
    }

    void restart() throws IOException {
        stop();
        start();
    }

    private void rollback(List<Service> started, Exception startError) throws IOException {
        for (int i = 0; i < started.size(); i++) {
            Service service = started.get(i);
            try {
                operations.stop(service);
                if (operations.running(service)) {
                    throw new IOException(service.label + "仍在运行");
                }
            } catch (IOException | RuntimeException rollbackError) {
                // Full ownership, including an existing MySQL, starts only after a successful startup.
                stopOrder = List.copyOf(started.subList(i, started.size()));
                var failure = new IOException(startError.getMessage() + "。回滚时无法停止 "
                        + service.label + "。可以在窗口中重试停服。", startError);
                failure.addSuppressed(rollbackError);
                throw failure;
            }
        }
    }
}
