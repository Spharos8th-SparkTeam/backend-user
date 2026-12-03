package com.spark.user.account;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// 첫 정산 계좌 DML 직전에 트랜잭션을 멈춘다. 순차 호출은 이 지점에서 다른 잠금 대기를 만들지 못한다.
public class AccountOverlapPause implements StatementInspector {

    public enum Target {
        NONE,
        INSERT,
        UPDATE
    }

    private static final AtomicReference<Target> TARGET = new AtomicReference<>(Target.NONE);
    private static final AtomicInteger PAUSED = new AtomicInteger();
    private static volatile CountDownLatch reached = new CountDownLatch(1);
    private static volatile CountDownLatch release = new CountDownLatch(1);

    public static void arm(Target target) {
        PAUSED.set(0);
        reached = new CountDownLatch(1);
        release = new CountDownLatch(1);
        TARGET.set(target);
    }

    public static void disarm() {
        TARGET.set(Target.NONE);
        release.countDown();
    }

    public static boolean awaitReached(long seconds) throws InterruptedException {
        return reached.await(seconds, TimeUnit.SECONDS);
    }

    @Override
    public String inspect(String sql) {
        Target target = TARGET.get();
        if (target == Target.NONE || sql == null || !holdsFirstWrite(target, sql)) {
            return sql;
        }
        if (PAUSED.getAndIncrement() != 0) {
            return sql;
        }
        reached.countDown();
        try {
            if (!release.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("정산 계좌 겹침 대기가 풀리지 않았습니다.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("정산 계좌 겹침 대기가 중단되었습니다.", exception);
        }
        return sql;
    }

    private static boolean holdsFirstWrite(Target target, String sql) {
        String normalized = sql.toLowerCase(Locale.ROOT);
        if (!normalized.contains("payout_account")) {
            return false;
        }
        if (target == Target.INSERT) {
            return normalized.contains("insert");
        }
        return target == Target.UPDATE && normalized.contains("update");
    }
}
