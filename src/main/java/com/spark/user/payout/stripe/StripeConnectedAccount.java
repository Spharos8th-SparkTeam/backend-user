package com.spark.user.payout.stripe;

public record StripeConnectedAccount(
        boolean detailsSubmitted,
        boolean payoutsEnabled,
        boolean currentlyDue) {
}
