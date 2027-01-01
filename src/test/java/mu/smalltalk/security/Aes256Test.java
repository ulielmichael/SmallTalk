package mu.smalltalk.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HexFormat;

import org.junit.jupiter.api.Test;

class Aes256Test {

    /** The official example of FIPS 197, appendix C.3. */
    @Test
    void matchesTheStandard() {
        HexFormat hex = HexFormat.of();
        Aes256 aes = new Aes256(hex.parseHex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"));
        byte[] plain = hex.parseHex("00112233445566778899aabbccddeeff");
        byte[] encrypted = aes.encrypt(plain);
        assertEquals("8ea2b7ca516745bfeafc49904b496089", hex.formatHex(encrypted));
        assertArrayEquals(plain, aes.decrypt(encrypted));
    }
}
