package com.xr.positiveaicode.utils;

import org.junit.jupiter.api.Test;
import org.springframework.util.DigestUtils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordUtilsTest {

    @Test
    void bcryptHashCanBeVerified() {
        String hashed = PasswordUtils.hash("password1");
        assertTrue(PasswordUtils.isBcryptHash(hashed));
        assertTrue(PasswordUtils.matches("password1", hashed));
        assertFalse(PasswordUtils.matches("password2", hashed));
        assertFalse(PasswordUtils.needsRehash(hashed));
    }

    @Test
    void bcryptUsesRandomSalt() {
        String first = PasswordUtils.hash("password1");
        String second = PasswordUtils.hash("password1");
        assertNotEquals(first, second);
        assertTrue(PasswordUtils.matches("password1", first));
        assertTrue(PasswordUtils.matches("password1", second));
    }

    @Test
    void legacyMd5StillMatchesAndNeedsRehash() {
        String legacy = DigestUtils.md5DigestAsHex(("positive" + "12345678").getBytes());
        assertTrue(PasswordUtils.matches("12345678", legacy));
        assertFalse(PasswordUtils.matches("87654321", legacy));
        assertTrue(PasswordUtils.needsRehash(legacy));
    }
}
