package com.jobtracker.tracker.link;

import java.net.URI;

public interface PageFetcher {

    FetchedPage fetch(URI url);
}
