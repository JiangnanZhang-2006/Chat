package qq.client;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class FileNames {
    private FileNames() {
    }

    public static String leaf(String filename) {
        if (filename == null || filename.isEmpty()) {
            return "";
        }
        Path name;
        try {
            name = Path.of(filename).getFileName();
        } catch (InvalidPathException ex) {
            return "";
        }
        if (name == null) {
            return "";
        }
        String text = name.toString();
        if (".".equals(text) || "..".equals(text)) {
            return "";
        }
        return text;
    }
}
