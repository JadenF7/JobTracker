package com.jobtracker.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;

import javax.sql.DataSource;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class ExclusiveJobsTest {

    @Autowired
    private ExclusiveJobs exclusive;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcClient jdbc;

    @Test
    void aSecondRunIsSkippedWhileTheFirstHoldsTheLock() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();

        CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> exclusive.runAlone("test-job", () -> {
            runs.incrementAndGet();
            started.countDown();
            await(finish);
        }));
        await(started);

        assertThat(exclusive.runAlone("test-job", runs::incrementAndGet)).isFalse();
        assertThat(exclusive.runAlone("other-job", () -> { })).isTrue();

        finish.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
        assertThat(exclusive.runAlone("test-job", runs::incrementAndGet)).isTrue();
        assertThat(runs).hasValue(2);
    }

    @Test
    void theLockIsReleasedWhenTheJobFails() {
        assertThatThrownBy(() -> exclusive.runAlone("failing-job", () -> {
            throw new IllegalStateException("board unavailable");
        })).hasMessage("board unavailable");

        assertThat(exclusive.runAlone("failing-job", () -> { })).isTrue();
    }

    @Test
    void aFailedUnlockClosesTheConnectionSoTheLockDoesNotOutliveTheJob() throws Exception {
        ExclusiveJobs unlockFails = new ExclusiveJobs(dataSource) {
            @Override
            boolean release(Connection connection, String name) {
                return false;
            }
        };

        assertThat(unlockFails.runAlone("stuck-job", () -> { })).isTrue();

        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (heldLocks("stuck-job") > 0 && Instant.now().isBefore(deadline)) {
            Thread.sleep(50);
        }
        assertThat(heldLocks("stuck-job")).isZero();
    }

    private long heldLocks(String name) {
        return jdbc.sql("""
                        SELECT count(*) FROM pg_locks
                        WHERE locktype = 'advisory' AND granted AND classid = ? AND objid = ? AND objsubid = 2""")
                .params(0x4A54, Integer.toUnsignedLong(name.hashCode()))
                .query(Long.class).single();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
