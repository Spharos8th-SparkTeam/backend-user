package com.spark.user.auth.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.function.Supplier;

@Component
public class SignupNicknameGenerator {

    public static final int MAX_LENGTH = 30;

    static final int GENERATED_LENGTH = 12;

    private static final char[] ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private final SecureRandom random = new SecureRandom();

    private final Supplier<String> source;

    @Autowired
    public SignupNicknameGenerator() {
        this(null);
    }

    SignupNicknameGenerator(Supplier<String> source) {
        this.source = source;
    }

    public String next() {
        if (source != null) {
            return source.get();
        }
        char[] chars = new char[GENERATED_LENGTH];
        for (int index = 0; index < chars.length; index++) {
            chars[index] = ALPHABET[random.nextInt(ALPHABET.length)];
        }
        return new String(chars);
    }
}
