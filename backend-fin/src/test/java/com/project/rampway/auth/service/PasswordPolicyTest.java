package com.project.rampway.auth.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {
    @Test
    void acceptsValidPassword() {
        assertTrue(PasswordPolicy.isValid("Rampway1!"));
        assertTrue(PasswordPolicy.isValid("test1234@"));
        assertTrue(PasswordPolicy.isValid("a1!" + "x".repeat(69)));
    }

    @Test
    void rejectsMissingRequirementsOrTooLong() {
        assertFalse(PasswordPolicy.isValid(null));
        assertFalse(PasswordPolicy.isValid("Ab1!def"));
        assertFalse(PasswordPolicy.isValid("abcdefgh1"));
        assertFalse(PasswordPolicy.isValid("abcdefgh!"));
        assertFalse(PasswordPolicy.isValid("12345678!"));
        assertFalse(PasswordPolicy.isValid("abcdefg 1"));
        assertFalse(PasswordPolicy.isValid("a1!" + "x".repeat(70)));
        assertFalse(PasswordPolicy.isValid("a1!" + "가".repeat(24)));
    }
}
