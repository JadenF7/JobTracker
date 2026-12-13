package com.jobtracker.tracker.link;

import java.net.URI;

public record FetchedPage(URI url, byte[] body) {
}
