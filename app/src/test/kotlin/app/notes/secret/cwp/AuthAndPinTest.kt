package app.notes.secret.cwp

import app.notes.secret.cwp.auth.Validation
import app.notes.secret.cwp.privatespace.PinCrypto
import app.notes.secret.cwp.privatespace.PinPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndPinTest {
    @Test fun emailValidation() {
        assertNull(Validation.email("rahul@example.com"))
        assertNotNull(Validation.email("rahul@"))
        assertNotNull(Validation.email(""))
        assertNotNull(Validation.email("no spaces@example.com"))
    }

    @Test fun passwordRules() {
        assertNull(Validation.password("Passw0rdOK"))
        assertNotNull(Validation.password("short1A"))
        assertNotNull(Validation.password("alllowercase1"))
        assertNotNull(Validation.password("ALLUPPERCASE1"))
        assertNotNull(Validation.password("NoDigitsHere"))
    }

    @Test fun confirmAndUsername() {
        assertNull(Validation.confirm("abc", "abc"))
        assertNotNull(Validation.confirm("abc", "abd"))
        assertNull(Validation.username("rahul.sharma_1"))
        assertNotNull(Validation.username("1abc"))
        assertNotNull(Validation.username("ab"))
        assertNotNull(Validation.username("has space"))
        assertEquals("rahul", Validation.normalizeUsername("  Rahul "))
    }

    @Test fun weakPinsAreRejected() {
        assertTrue(PinPolicy.isWeak("000000"))
        assertTrue(PinPolicy.isWeak("123456"))
        assertTrue(PinPolicy.isWeak("654321"))
        assertTrue(PinPolicy.isWeak("121212"))
        assertTrue(PinPolicy.isWeak("12345"))
        assertFalse(PinPolicy.isWeak("483915"))
    }

    @Test fun lockoutGrowsAndIsNeverPermanent() {
        assertEquals(0L, PinPolicy.lockDelayMs(2))
        assertEquals(30_000L, PinPolicy.lockDelayMs(3))
        assertTrue(PinPolicy.lockDelayMs(5) > PinPolicy.lockDelayMs(4))
        assertEquals(60 * 60_000L, PinPolicy.lockDelayMs(50)) // capped at one hour
    }

    @Test fun pinVerifierIsDeterministicSaltedAndNotThePin() {
        val salt = PinCrypto.newSalt()
        val a = PinCrypto.deriveVerifier("483915".toCharArray(), salt, iterations = 1_000)
        val b = PinCrypto.deriveVerifier("483915".toCharArray(), salt, iterations = 1_000)
        val otherSalt = PinCrypto.deriveVerifier("483915".toCharArray(), PinCrypto.newSalt(), iterations = 1_000)
        val otherPin = PinCrypto.deriveVerifier("483916".toCharArray(), salt, iterations = 1_000)
        assertArrayEquals(a, b)
        assertFalse(a.contentEquals(otherSalt))
        assertFalse(a.contentEquals(otherPin))
        assertEquals(32, a.size)
    }
}
