package com.spark.user.payout.stripe;

import java.util.List;
import java.util.UUID;

public interface StripeConnectClient {

    String createExpressAccount(UUID memberUuid, String contactEmail, String displayName);

    StripeAccountLink createAccountLink(String stripeAccountId, String linkType);

    StripeConnectedAccount retrieveAccount(String stripeAccountId);

    List<StripeBankAccount> listExternalBankAccounts(String stripeAccountId);

    void deleteExternalBankAccount(String stripeAccountId, String externalAccountId);
}
