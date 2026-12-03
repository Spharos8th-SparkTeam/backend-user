package com.spark.user.account;

public record EncryptedAccountNumber(String cipherText, String keyId) {
}
