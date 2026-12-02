package com.spark.user.auth;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

final class LoginJwtIssuanceCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        return present(environment, Rs256LoginAccessToken.PRIVATE_KEY)
                && present(environment, Rs256LoginAccessToken.PUBLIC_KEY)
                && present(environment, Rs256LoginAccessToken.ISSUER)
                && present(environment, Rs256LoginAccessToken.AUDIENCE)
                && present(environment, Rs256LoginAccessToken.TTL);
    }

    private static boolean present(Environment environment, String name) {
        String value = environment.getProperty(name);
        return value != null && !value.isBlank();
    }
}

final class LoginJwtVerificationCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        return present(environment, Rs256LoginAccessToken.PUBLIC_KEY)
                && present(environment, Rs256LoginAccessToken.ISSUER)
                && present(environment, Rs256LoginAccessToken.AUDIENCE);
    }

    private static boolean present(Environment environment, String name) {
        String value = environment.getProperty(name);
        return value != null && !value.isBlank();
    }
}
