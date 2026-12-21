package com.bitcoinwatch.security;

import java.nio.charset.StandardCharsets;

import org.springframework.stereotype.Component;

@Component
public class PasswordPolicy {

    private static final int MIN_LENGTH = 12;
    private static final int MAX_BCRYPT_BYTES = 72;

    public void validate(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new IllegalArgumentException("비밀번호는 12자 이상이어야 합니다.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            throw new IllegalArgumentException("비밀번호는 UTF-8 기준 72바이트 이하여야 합니다.");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSymbol = password.chars().anyMatch(value -> !Character.isLetterOrDigit(value));
        if (!(hasLetter && hasDigit && hasSymbol)) {
            throw new IllegalArgumentException("비밀번호에는 문자, 숫자, 특수문자가 모두 필요합니다.");
        }
    }
}
