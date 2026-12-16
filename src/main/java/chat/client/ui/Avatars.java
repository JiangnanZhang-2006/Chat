package chat.client.ui;

import javafx.scene.image.Image;
import chat.protocol.Avatar;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class Avatars {
    private static final Map<String, Image> CACHE = new HashMap<>();
    private static final Set<String> MISSING = new HashSet<>();

    private Avatars() {
    }

    public static Image image(Avatar avatar) {
        if (avatar == null || !avatar.present()) {
            return null;
        }
        String data = avatar.data();
        Image cached = CACHE.get(data);
        if (cached != null) {
            return cached;
        }
        if (MISSING.contains(data)) {
            return null;
        }
        byte[] bytes = decode(data);
        Image image = bytes == null ? null : read(bytes);
        if (image == null) {
            MISSING.add(data);
            return null;
        }
        CACHE.put(data, image);
        return image;
    }

    private static byte[] decode(String data) {
        try {
            return Base64.getDecoder().decode(data);
        } catch (IllegalArgumentException ex) {
            try {
                return Base64.getMimeDecoder().decode(data);
            } catch (IllegalArgumentException again) {
                return null;
            }
        }
    }

    private static Image read(byte[] bytes) {
        if (bytes.length == 0) {
            return null;
        }
        Image image = new Image(new ByteArrayInputStream(bytes));
        if (image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return null;
        }
        return image;
    }
}
