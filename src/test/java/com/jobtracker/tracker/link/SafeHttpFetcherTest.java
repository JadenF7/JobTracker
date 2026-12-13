package com.jobtracker.tracker.link;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeHttpFetcherTest {

    private static final String PAGE = "<html><head><title>Backend Engineer</title></head></html>";

    private HttpServer server;
    private int port;
    private final AtomicInteger requests = new AtomicInteger();

    private final Map<String, List<String>> dns = Map.of(
            "localhost", List.of("127.0.0.1"),
            "internal.test", List.of("10.0.0.5"),
            "metadata.test", List.of("169.254.169.254"),
            "mixed.test", List.of("8.8.8.8", "10.0.0.5"));

    private SafeHttpFetcher fetcher;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/job", exchange -> respond(exchange, 200, "text/html; charset=utf-8", PAGE));
        server.createContext("/json", exchange -> respond(exchange, 200, "application/json", "{}"));
        server.createContext("/missing", exchange -> respond(exchange, 404, "text/html", "gone"));
        server.createContext("/huge", exchange -> respond(exchange, 200, "text/html",
                "x".repeat(SafeHttpFetcher.MAX_BYTES + 1)));
        server.createContext("/slow", exchange -> {
            sleep(2_000);
            respond(exchange, 200, "text/html", PAGE);
        });
        server.createContext("/to-internal", exchange -> redirect(exchange, "http://internal.test/admin"));
        server.createContext("/to-metadata", exchange -> redirect(exchange, "http://metadata.test/latest/meta-data/"));
        server.createContext("/hop", exchange -> {
            int left = Integer.parseInt(exchange.getRequestURI().getQuery());
            redirect(exchange, left == 0 ? "/job" : "/hop?" + (left - 1));
        });
        server.start();
        port = server.getAddress().getPort();
        fetcher = new SafeHttpFetcher(this::lookUp,
                address -> address.isLoopbackAddress() || AddressRules.isPublic(address),
                Duration.ofMillis(800));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void fetchesAnHtmlPage() {
        FetchedPage page = fetcher.fetch(url("localhost", "/job"));

        assertThat(new String(page.body(), StandardCharsets.UTF_8)).isEqualTo(PAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "ftp://jobs.test/job", "gopher://jobs.test/", "jar:file:/x.jar!/"})
    void onlyFetchesHttpAndHttps(String link) {
        assertThatThrownBy(() -> fetcher.fetch(URI.create(link))).isInstanceOf(BlockedAddressException.class);
        assertThat(requests).hasValue(0);
    }

    @Test
    void refusesLinksWithAUserNameAndPassword() {
        assertThatThrownBy(() -> fetcher.fetch(URI.create("http://user:secret@localhost:" + port + "/job")))
                .isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void refusesAHostThatResolvesToAPrivateAddress() {
        assertThatThrownBy(() -> fetcher.fetch(url("internal.test", "/admin")))
                .isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void refusesAHostIfAnyOfItsAddressesIsPrivate() {
        assertThatThrownBy(() -> fetcher.fetch(url("mixed.test", "/job")))
                .isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void theRealRulesBlockThisMachine() throws Exception {
        SafeHttpFetcher strict = new SafeHttpFetcher(InetAddress::getAllByName, AddressRules::isPublic,
                Duration.ofMillis(800));

        assertThatThrownBy(() -> strict.fetch(URI.create("http://127.0.0.1:" + port + "/job")))
                .isInstanceOf(BlockedAddressException.class);
        assertThatThrownBy(() -> strict.fetch(URI.create("http://localhost:" + port + "/job")))
                .isInstanceOf(BlockedAddressException.class);
        assertThatThrownBy(() -> strict.fetch(URI.create("http://[::1]:" + port + "/job")))
                .isInstanceOf(BlockedAddressException.class);
        assertThat(requests).hasValue(0);
    }

    @Test
    void checksEveryRedirectAgainstTheSameRules() {
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/to-internal")))
                .isInstanceOf(BlockedAddressException.class);
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/to-metadata")))
                .isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void followsUpToThreeRedirects() {
        FetchedPage page = fetcher.fetch(url("localhost", "/hop?2"));

        assertThat(page.url().getPath()).isEqualTo("/job");
        assertThat(requests).hasValue(4);
    }

    @Test
    void stopsAfterThreeRedirects() {
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/hop?3")))
                .isInstanceOf(PageFetchException.class)
                .hasMessageContaining("redirects");
    }

    @Test
    void onlyAcceptsHtml() {
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/json")))
                .isInstanceOf(PageFetchException.class)
                .hasMessageContaining("Not an HTML page");
    }

    @Test
    void stopsReadingAfterTwoMegabytes() {
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/huge")))
                .isInstanceOf(PageFetchException.class)
                .hasMessageContaining("larger than");
    }

    @Test
    void timesOut() {
        long start = System.nanoTime();

        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/slow")))
                .isInstanceOf(PageFetchException.class)
                .hasMessageContaining("too long");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1_800));
    }

    @Test
    void anErrorStatusIsAFailedFetch() {
        assertThatThrownBy(() -> fetcher.fetch(url("localhost", "/missing")))
                .isInstanceOf(PageFetchException.class)
                .isNotInstanceOf(BlockedAddressException.class);
    }

    private InetAddress[] lookUp(String host) throws UnknownHostException {
        List<String> addresses = dns.get(host);
        if (addresses == null) {
            return InetAddress.getAllByName(host);
        }
        InetAddress[] resolved = new InetAddress[addresses.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = InetAddress.getByName(addresses.get(i));
        }
        return resolved;
    }

    private URI url(String host, String pathAndQuery) {
        return URI.create("http://" + host + ":" + port + pathAndQuery);
    }

    private void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        requests.incrementAndGet();
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        } catch (IOException ignored) {
        }
    }

    private void redirect(HttpExchange exchange, String location) throws IOException {
        requests.incrementAndGet();
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
