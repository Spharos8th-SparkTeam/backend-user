package com.spark.user.payout.stripe;

public record StripeBankAccount(
        String id,
        String holderName,
        String bankName,
        String bankCode,
        String last4,
        String status,
        boolean defaultForCurrency) {
}
