package com.spark.user.payout.stripe;

import java.util.List;

public record StripeConnectedAccount(
        boolean detailsSubmitted,
        boolean payoutsEnabled,
        boolean currentlyDue,
        List<StripeBankAccount> bankAccounts) {

    public StripeConnectedAccount(boolean detailsSubmitted, boolean payoutsEnabled, boolean currentlyDue) {
        this(detailsSubmitted, payoutsEnabled, currentlyDue, List.of());
    }

    public StripeConnectedAccount {
        bankAccounts = bankAccounts == null ? List.of() : List.copyOf(bankAccounts);
    }
}
