package com.spark.user.payout.stripe;

import java.util.UUID;

public interface StripeConnectClient {

    String createExpressAccount(UUID memberUuid, String contactEmail, String displayName);

    StripeAccountLink createAccountLink(String stripeAccountId, String linkType);

    StripeConnectedAccount retrieveAccount(String stripeAccountId);
}
