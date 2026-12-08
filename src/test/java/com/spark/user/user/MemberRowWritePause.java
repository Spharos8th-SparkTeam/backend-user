package com.spark.user.user;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// 첫 회원 UPDATE 직전에 트랜잭션을 멈춘다. 다른 트랜잭션은 같은 행 잠금에서 기다린다.
public class MemberRowWritePause implements StatementInspector {

    private static final AtomicInteger PAUSED = new AtomicInteger();
    private static volatile boolean armed;
    private static volatile CountDownLatch reached = new CountDownLatch(1);
    private static volatile CountDownLatch release = new CountDownLatch(1);

    public static void arm() {
        PAUSED.set(0);
        reached = new CountDownLatch(1);
        release = new CountDownLatch(1);
        armed = true;
    }

    public static void disarm() {
        armed = false;
        release.countDown();
    }

    public static boolean awaitReached(long seconds) throws InterruptedException {
        return reached.await(seconds, TimeUnit.SECONDS);
    }

    @Override
    public String inspect(String sql) {
        if (!armed || sql == null || !memberUpdate(sql)) {
            return sql;
        }
        if (PAUSED.getAndIncrement() != 0) {
            return sql;
        }
        reached.countDown();
        try {
            if (!release.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("회원 행 겹침 대기가 풀리지 않았습니다.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("회원 행 겹침 대기가 중단되었습니다.", exception);
        }
        return sql;
    }

    private static boolean memberUpdate(String sql) {
        String normalized = sql.toLowerCase(Locale.ROOT).trim();
        if (!normalized.startsWith("update")) {
            return false;
        }
        return normalized.contains("member")
                && !normalized.contains("member_credential")
                && !normalized.contains("shipping_address")
                && !normalized.contains("email_challenge");
    }
}
