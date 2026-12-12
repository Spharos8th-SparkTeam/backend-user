package com.spark.user.email;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

// 팀 합의 전 로컬 검증용 임시값. application.yml과 같은 수를 둔다.
@Getter
@Setter
@Validated
@Component
@ConfigurationProperties(prefix = "user.email-verification")
public class EmailVerificationLimitProperties {

    @NotNull
    private Duration resendInterval = Duration.ofSeconds(60);

    @Min(1)
    private int sendLimitPerHour = 5;

    @Min(1)
    private int maxFailedAttempts = 5;

    @NotNull
    private Duration attemptLockDuration = Duration.ofMinutes(15);
}
