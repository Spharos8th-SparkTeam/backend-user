package com.spark.user.payout.stripe;

public interface StripeConnectClient {

    StripeAccountLink createOnboardingLink(String stripeAccountId);

    StripeConnectedAccount retrieveAccount(String stripeAccountId);
}
