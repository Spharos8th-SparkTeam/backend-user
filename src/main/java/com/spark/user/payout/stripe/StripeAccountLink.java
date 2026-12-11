package com.spark.user.payout.stripe;

import java.time.Instant;

public record StripeAccountLink(String url, Instant expiresAt) {
}
