package chat.client;

import java.nio.file.Files;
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

    public static Path unused(Path directory, String filename) {
        Path direct = directory.resolve(filename);
        if (!Files.exists(direct)) {
            return direct;
        }
        String stem = filename;
        String ext = "";
        int dot = filename.lastIndexOf('.');
        if (dot > 0) {
            stem = filename.substring(0, dot);
            ext = filename.substring(dot);
        }
        for (int number = 1; ; number++) {
            Path candidate = directory.resolve(stem + " (" + number + ")" + ext);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
    }
}
