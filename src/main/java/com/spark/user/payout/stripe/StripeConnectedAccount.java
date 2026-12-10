package com.spark.user.payout.stripe;

import java.util.List;

public record StripeConnectedAccount(
        boolean recipientCapabilityActive,
        boolean currentlyDue,
        boolean bankSummaryAvailable,
        List<StripeBankAccount> bankAccounts) {

    public StripeConnectedAccount {
        bankAccounts = bankAccounts == null ? List.of() : List.copyOf(bankAccounts);
    }

    public static StripeConnectedAccount withoutBankSummary(
            boolean recipientCapabilityActive,
            boolean currentlyDue) {
        return new StripeConnectedAccount(recipientCapabilityActive, currentlyDue, false, List.of());
    }
}
