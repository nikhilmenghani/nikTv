package com.nikhil.niktv.ci;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.robolectric.internal.dependency.MavenDependencyResolver;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.plugins.DefaultSdkProvider;

/** Dependency preparation only: never loads application classes or executes tests. */
public final class PrefetchTestSdks {
    public static void main(String[] args) throws Exception {
        TreeSet<Integer> requested = new TreeSet<>();
        Pattern declarations = Pattern.compile("\\bsdk\\s*=\\s*\\[([^]]+)]");
        try (var files = Files.walk(Path.of(args[0]))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".kt") || p.toString().endsWith(".java")).toList()) {
                if (file.getFileName().toString().equals("PrefetchTestSdks.java")) continue;
                String source = Files.readString(file);
                Matcher sdk = declarations.matcher(source);
                if (source.contains("RobolectricTestRunner::class") && !sdk.find())
                    throw new IllegalStateException("Declare a test SDK before offline CI: " + file.getFileName());
                sdk.reset();
                while (sdk.find()) for (String value : sdk.group(1).split(",")) {
                    if (!value.isBlank()) requested.add(Integer.parseInt(value.trim()));
                }
            }
        }
        try (DownloadResolver resolver = new DownloadResolver()) {
            var available = new DefaultSdkProvider(resolver).getSdks();
            for (int api : requested) {
                Sdk sdk = available.stream().filter(s -> s.getApiLevel() == api).findFirst().orElseThrow();
                if (!Files.isRegularFile(sdk.getJarPath())) throw new IllegalStateException("Missing Android test SDK " + api);
                System.out.println("Prepared offline Android test SDK " + api);
            }
        }
    }

    // Robolectric's default downloader starts non-daemon workers only on cache misses.
    // Own and stop them so a cold-cache JavaExec exits just like a warm-cache one.
    static final class DownloadResolver extends MavenDependencyResolver implements AutoCloseable {
        ExecutorService downloads; // Assigned by the superclass constructor's factory call; no initializer.
        @Override protected ExecutorService createExecutorService() {
            downloads = Executors.newFixedThreadPool(2, task -> {
                Thread thread = new Thread(task, "ci-sdk-download");
                thread.setDaemon(true);
                return thread;
            });
            return downloads;
        }
        @Override public void close() { downloads.shutdownNow(); }
    }
}
