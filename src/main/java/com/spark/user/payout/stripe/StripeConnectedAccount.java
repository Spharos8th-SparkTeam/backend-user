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

    public static StripeConnectedAccount withBanks(
            boolean recipientCapabilityActive,
            boolean currentlyDue,
            List<StripeBankAccount> bankAccounts) {
        return new StripeConnectedAccount(recipientCapabilityActive, currentlyDue, true, bankAccounts);
    }
}
