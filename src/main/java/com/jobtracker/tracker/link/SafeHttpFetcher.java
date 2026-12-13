package com.jobtracker.tracker.link;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

@Component
public class SafeHttpFetcher implements PageFetcher {

    static final int MAX_REDIRECTS = 3;
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final Resolver resolver;
    private final Predicate<InetAddress> allowed;
    private final Duration timeout;
    private final HttpClient client;

    @Autowired
    public SafeHttpFetcher() {
        this(InetAddress::getAllByName, AddressRules::isPublic, Duration.ofSeconds(5));
    }

    SafeHttpFetcher(Resolver resolver, Predicate<InetAddress> allowed, Duration timeout) {
        this.resolver = resolver;
        this.allowed = allowed;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout)
                .build();
    }

    @Override
    public FetchedPage fetch(URI url) {
        long deadline = System.nanoTime() + timeout.toNanos();
        URI current = url;
        for (int redirects = 0; ; redirects++) {
            checkAllowed(current);
            HttpResponse<InputStream> response = send(current, deadline);
            int status = response.statusCode();
            if (REDIRECTS.contains(status)) {
                closeQuietly(response.body());
                if (redirects == MAX_REDIRECTS) {
                    throw new PageFetchException("More than " + MAX_REDIRECTS + " redirects");
                }
                current = nextLocation(current, response);
                continue;
            }
            if (status < 200 || status > 299) {
                closeQuietly(response.body());
                throw new PageFetchException("The page answered " + status);
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (!contentType.toLowerCase(Locale.ROOT).startsWith("text/html")) {
                closeQuietly(response.body());
                throw new PageFetchException("Not an HTML page: " + contentType);
            }
            return new FetchedPage(current, readLimited(response.body(), deadline));
        }
    }

    private void checkAllowed(URI url) {
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new BlockedAddressException("Only http and https links can be fetched");
        }
        if (url.getRawUserInfo() != null) {
            throw new BlockedAddressException("Links with a user name or password are not fetched");
        }
        String host = url.getHost();
        if (host == null || host.isBlank()) {
            throw new BlockedAddressException("The link has no host");
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new PageFetchException("Unknown host " + host, e);
        }
        for (InetAddress address : addresses) {
            if (!allowed.test(address)) {
                throw new BlockedAddressException(host + " points to an address that is not public");
            }
        }
    }

    private HttpResponse<InputStream> send(URI url, long deadline) {
        Duration remaining = remaining(deadline);
        HttpRequest request = HttpRequest.newBuilder(url)
                .timeout(remaining)
                .header("User-Agent", "JobTracker/0.1")
                .header("Accept", "text/html")
                .GET()
                .build();
        CompletableFuture<HttpResponse<InputStream>> future =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        try {
            return future.get(remaining.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new PageFetchException("The page took too long to answer", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof HttpTimeoutException) {
                throw new PageFetchException("The page took too long to answer", e.getCause());
            }
            throw new PageFetchException("Could not reach the page", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PageFetchException("Interrupted", e);
        }
    }

    private static URI nextLocation(URI current, HttpResponse<?> response) {
        String location = response.headers().firstValue("Location")
                .orElseThrow(() -> new PageFetchException("A redirect without a location"));
        try {
            return current.resolve(location.strip());
        } catch (IllegalArgumentException e) {
            throw new PageFetchException("A redirect to an invalid location", e);
        }
    }

    private byte[] readLimited(InputStream body, long deadline) {
        CompletableFuture<byte[]> read = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try (body) {
                byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                read.complete(bytes);
            } catch (IOException e) {
                read.completeExceptionally(e);
            }
        });
        byte[] bytes;
        try {
            bytes = read.get(remaining(deadline).toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            closeQuietly(body);
            throw new PageFetchException("The page took too long to send", e);
        } catch (ExecutionException e) {
            throw new PageFetchException("Could not read the page", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PageFetchException("Interrupted", e);
        }
        if (bytes.length > MAX_BYTES) {
            throw new PageFetchException("The page is larger than " + MAX_BYTES + " bytes");
        }
        return bytes;
    }

    private static Duration remaining(long deadline) {
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) {
            throw new PageFetchException("The page took too long to answer");
        }
        return Duration.ofNanos(nanos);
    }

    private static void closeQuietly(InputStream body) {
        try {
            body.close();
        } catch (IOException ignored) {
        }
    }
}
