package com.spark.user.payout.stripe;

public record StripeConnectedAccount(
        boolean detailsSubmitted,
        boolean payoutsEnabled,
        boolean currentlyDue,
        String holderName,
        String bankName,
        String last4) {

    public StripeConnectedAccount(boolean detailsSubmitted, boolean payoutsEnabled, boolean currentlyDue) {
        this(detailsSubmitted, payoutsEnabled, currentlyDue, null, null, null);
    }
}
