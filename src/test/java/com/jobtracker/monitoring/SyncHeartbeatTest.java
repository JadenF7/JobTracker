package com.jobtracker.monitoring;

import com.jobtracker.ingestion.SyncFinished;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class SyncHeartbeatTest {

    private HttpServer server;
    private final AtomicInteger pings = new AtomicInteger();
    private volatile int reply = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ping", exchange -> {
            pings.incrementAndGet();
            exchange.sendResponseHeaders(reply, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void pingsAfterASyncThatSyncedAnyBoard() {
        heartbeat(url()).onSyncFinished(new SyncFinished(170, 1));

        assertThat(pings).hasValue(1);
    }

    @Test
    void staysQuietWhenEveryBoardFailedSoTheMonitorNotices() {
        heartbeat(url()).onSyncFinished(new SyncFinished(0, 171));

        assertThat(pings).hasValue(0);
    }

    @Test
    void staysQuietWhenBoardsWereOnlySkippedOrFailed() {
        heartbeat(url()).onSyncFinished(new SyncFinished(0, 170, 1));

        assertThat(pings).hasValue(0);
    }

    @Test
    void aFailedPingNeverLogsTheSecretUrl(CapturedOutput output) {
        String secret = "http://127.0.0.1:1/ping/secret-check-id";

        heartbeat(secret).onSyncFinished(new SyncFinished(171, 0));

        assertThat(output).contains("Heartbeat ping failed").doesNotContain("secret-check-id");
    }

    @Test
    void aZeroOrNegativeStaleLimitIsRejected() {
        assertThatThrownBy(() -> new MonitoringProperties(Duration.ZERO, null))
                .hasMessageContaining("stale-after");
        assertThatThrownBy(() -> new MonitoringProperties(Duration.ofMinutes(-5), null))
                .hasMessageContaining("stale-after");
    }

    @Test
    void doesNothingWithoutAUrl() {
        assertThatCode(() -> heartbeat(null).onSyncFinished(new SyncFinished(171, 0))).doesNotThrowAnyException();
        assertThat(pings).hasValue(0);
    }

    @Test
    void aFailingMonitorNeverBreaksTheSync() {
        reply = 500;
        assertThatCode(() -> heartbeat(url()).onSyncFinished(new SyncFinished(171, 0))).doesNotThrowAnyException();

        server.stop(0);
        assertThatCode(() -> heartbeat(url()).onSyncFinished(new SyncFinished(171, 0))).doesNotThrowAnyException();
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/ping";
    }

    private static SyncHeartbeat heartbeat(String url) {
        return new SyncHeartbeat(new MonitoringProperties(Duration.ofHours(1), url));
    }
}
