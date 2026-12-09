package com.spark.user.payout.stripe;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "stripe.connect")
public class StripeConnectProperties {

    private String secretKey = "";

    private String returnUrl = "";

    private String refreshUrl = "";

    private String apiBaseUrl = "https://api.stripe.com";

    private String apiVersion = "2026-11-18.preview";

    private String country = "kr";

    private String currency = "krw";
}
