package com.spark.user.payout.stripe;

public class StripeConnectException extends RuntimeException {

    public StripeConnectException() {
        super("stripe connect request failed");
    }
}
