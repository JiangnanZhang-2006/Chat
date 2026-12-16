package chat.client.update;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class UpdateReleaseTest {
    private static final String PAYLOAD = "Chat update 1\n1.0.10\nmacos-arm64 10 " + "a".repeat(64)
            + "\nwindows-x64 20 " + "b".repeat(64) + "\n";

    @Test
    void selectsPlatformAndComparesVersionsNumerically() throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] manifest = sign(PAYLOAD, keys);
        UpdateRelease mac = UpdateRelease.read(manifest, keys.getPublic(), false);
        UpdateRelease win = UpdateRelease.read(manifest, keys.getPublic(), true);
        assertEquals("Chat-1.0.10.dmg", mac.assetName(false));
        assertEquals("Chat-1.0.10.msi", win.assetName(true));
        assertEquals(10, mac.size());
        assertEquals(20, win.size());
        assertTrue(mac.newerThan("1.0.9"));
        assertFalse(mac.newerThan("1.0.10"));
        assertFalse(mac.newerThan("1.1.0"));
    }

    @Test
    void rejectsTamperedAndMalformedManifests() throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        assertThrows(IOException.class, () -> UpdateRelease.read(sign(PAYLOAD, other), keys.getPublic(), false));
        assertThrows(IOException.class, () -> UpdateRelease.read(
                sign(PAYLOAD.replace("macos-arm64", "somewhere-else"), keys), keys.getPublic(), false));
        assertThrows(IOException.class, () -> UpdateRelease.read(
                sign(PAYLOAD.replace("macos-arm64 10", "macos-arm64 999999999"), keys), keys.getPublic(), true));
    }

    private static byte[] sign(String payload, KeyPair keys) throws Exception {
        byte[] bytes = payload.getBytes(StandardCharsets.US_ASCII);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(keys.getPrivate());
        signer.update(bytes);
        var base64 = Base64.getEncoder();
        return (base64.encodeToString(bytes) + "\n" + base64.encodeToString(signer.sign()) + "\n")
                .getBytes(StandardCharsets.US_ASCII);
    }
}
