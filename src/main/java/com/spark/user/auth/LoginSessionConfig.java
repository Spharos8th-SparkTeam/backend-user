package com.spark.user.auth;

import com.spark.user.auth.repository.MemberLoginSessionRepository;
import com.spark.user.auth.repository.MemberLoginSessionTokenRepository;
import com.spark.user.auth.service.LoginSessionStore;
import com.spark.user.auth.service.MemoryLoginSessionStore;
import com.spark.user.auth.service.MysqlLoginSessionStore;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;

@Configuration
public class LoginSessionConfig {

    static final String ABSOLUTE_TTL = "user.login-session.absolute-ttl";

    @Bean
    LoginSessionStore loginSessionStore(
            ObjectProvider<MemberLoginSessionRepository> sessions,
            ObjectProvider<MemberLoginSessionTokenRepository> tokens,
            ObjectProvider<MemberRepository> members,
            ObjectProvider<PlatformTransactionManager> transactionManager,
            Clock clock,
            Environment environment) {
        Duration absoluteTtl = absoluteTtl(environment);
        MemberLoginSessionRepository sessionRepository = sessions.getIfAvailable();
        if (sessionRepository == null) {
            return new MemoryLoginSessionStore(clock, absoluteTtl, members);
        }
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        if (manager == null) {
            throw new IllegalStateException("로그인 세션 트랜잭션이 연결되지 않았습니다.");
        }
        return new MysqlLoginSessionStore(
                sessionRepository,
                tokens.getIfAvailable(),
                members.getIfAvailable(),
                manager,
                clock,
                absoluteTtl);
    }

    private static Duration absoluteTtl(Environment environment) {
        String value = environment.getProperty(ABSOLUTE_TTL, "P14D");
        if (value.isBlank()) {
            return Duration.parse("P14D");
        }
        return Duration.parse(value);
    }
}
