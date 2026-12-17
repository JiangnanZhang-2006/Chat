package chat.admin;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class ManagedTunnel {
    private ManagedTunnel() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("缺少 frpc 可执行文件路径");
        }
        Process child = new ProcessBuilder(args[0], "-n", "--disable_log_color")
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        child.getOutputStream().close();
        Thread.startVirtualThread(() -> {
            try {
                // This pipe belongs exclusively to the manager. EOF also covers abrupt manager exit.
                while (System.in.read() >= 0) {
                    // The tunnel is stopped when the manager closes the pipe.
                }
            } catch (IOException ignored) {
                // A broken pipe also means that the manager is gone.
            } finally {
                child.destroy();
                try {
                    if (!child.waitFor(5, TimeUnit.SECONDS)) {
                        child.destroyForcibly();
                    }
                } catch (InterruptedException ex) {
                    child.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
            }
        });
        System.exit(child.waitFor());
    }
}
