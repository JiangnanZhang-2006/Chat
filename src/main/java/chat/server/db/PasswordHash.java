package chat.server.db;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

final class PasswordHash {
    private static final int MEMORY_KIB = 19 * 1024;
    private static final int ITERATIONS = 2;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private static final String PREFIX = "$argon2id$v=19$m=" + MEMORY_KIB + ",t=" + ITERATIONS + ",p=1$";
    private static final Pattern LEGACY = Pattern.compile("[a-fA-F0-9]{40}");
    private static final Base64.Encoder ENCODER = Base64.getEncoder().withoutPadding();
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHash() {}

    static String create(String password) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return PREFIX + ENCODER.encodeToString(salt) + "$" + ENCODER.encodeToString(derive(password, salt));
    }

    static boolean legacy(String stored) {
        return LEGACY.matcher(stored).matches();
    }

    static boolean matches(String password, String stored) {
        if (legacy(stored)) {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-1").digest(password.getBytes(StandardCharsets.UTF_8));
                return MessageDigest.isEqual(hash, HexFormat.of().parseHex(stored));
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
        if (!stored.startsWith(PREFIX)) {
            return false;
        }
        String[] fields = stored.substring(PREFIX.length()).split("\\$", -1);
        if (fields.length != 2 || fields[0].length() != 22 || fields[1].length() != 43) {
            return false;
        }
        try {
            var decoder = Base64.getDecoder();
            byte[] salt = decoder.decode(fields[0]);
            byte[] hash = decoder.decode(fields[1]);
            return MessageDigest.isEqual(hash, derive(password, salt));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        var parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(MEMORY_KIB).withIterations(ITERATIONS).withParallelism(1)
                .withSalt(salt).build();
        var argon = new Argon2BytesGenerator();
        argon.init(parameters);
        byte[] input = password.getBytes(StandardCharsets.UTF_8);
        byte[] hash = new byte[HASH_BYTES];
        try {
            argon.generateBytes(input, hash);
            return hash;
        } finally {
            Arrays.fill(input, (byte) 0);
        }
    }
}
