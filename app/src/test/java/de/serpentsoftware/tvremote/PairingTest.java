package de.serpentsoftware.tvremote;

import static org.junit.Assert.assertEquals;

import java.math.BigInteger;
import java.security.interfaces.RSAPublicKey;

import org.junit.Test;

public class PairingTest {
    private static RSAPublicKey key(long modulus, long exponent) {
        return new RSAPublicKey() {
            @Override public BigInteger getPublicExponent() { return BigInteger.valueOf(exponent); }
            @Override public BigInteger getModulus() { return BigInteger.valueOf(modulus); }
            @Override public String getAlgorithm() { return "RSA"; }
            @Override public String getFormat() { return null; }
            @Override public byte[] getEncoded() { return null; }
        };
    }

    @Test
    public void secretMatchesReferenceImplementation() {
        // Expected value computed with the androidtvremote2 algorithm (Python):
        // sha256(n1 | e1 | n2 | e2 | bytes.fromhex(code[2:])), integers as minimal big-endian bytes
        byte[] s = Pairing.secret(key(0xC0FFEE1234567L, 65537), key(0xBEEF99, 3), "00A1B2");
        StringBuilder hex = new StringBuilder();
        for (byte b : s) hex.append(String.format("%02x", b));
        assertEquals("fa8e25fa6b03d4d2261c16a8ae50853a34b54197d951ed4d2baf22d1529ce56a", hex.toString());
    }

    @Test
    public void unsignedDropsSignByte() {
        assertEquals(1, Pairing.unsigned(BigInteger.valueOf(0xFF)).length);
        assertEquals(3, Pairing.unsigned(BigInteger.valueOf(65537)).length);
    }
}
