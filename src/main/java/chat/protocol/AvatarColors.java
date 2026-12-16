package chat.protocol;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class AvatarColors {
    private static final String[] ALL = {"#3D5A80", "#2F6F4E", "#8C3A4A", "#4E4A7A"};
    private static final Set<String> KNOWN = Set.of(ALL);

    private AvatarColors() {
    }

    public static String pick() {
        return ALL[ThreadLocalRandom.current().nextInt(ALL.length)];
    }

    public static String normalize(String color) {
        if (color != null && KNOWN.contains(color)) {
            return color;
        }
        return ALL[0];
    }

    public static String forName(String name) {
        int hash = 0;
        if (name != null) {
            for (int index = 0; index < name.length(); index++) {
                hash = 31 * hash + name.charAt(index);
            }
        }
        return ALL[Math.floorMod(hash, ALL.length)];
    }
}
