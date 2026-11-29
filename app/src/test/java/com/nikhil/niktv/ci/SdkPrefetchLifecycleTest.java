package com.nikhil.niktv.ci;

import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class SdkPrefetchLifecycleTest {
    @Test public void startedDownloadWorkersDoNotKeepWarmupAliveAndAreClosed() throws Exception {
        PrefetchTestSdks.DownloadResolver resolver = new PrefetchTestSdks.DownloadResolver();
        try (resolver) {
            // Exercise the worker creation that only cold SDK caches trigger. No HTTP is performed.
            assertTrue(resolver.downloads.submit(() -> Thread.currentThread().isDaemon()).get(2, TimeUnit.SECONDS));
        }
        assertTrue(resolver.downloads.awaitTermination(2, TimeUnit.SECONDS));
    }
}
