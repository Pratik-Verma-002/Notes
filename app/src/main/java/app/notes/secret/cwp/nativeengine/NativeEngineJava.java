package app.notes.secret.cwp.nativeengine;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asynchronous Java API of the Rust engine. Work runs on one background thread (the engine parallelises
 * internally), and results or errors arrive through {@link CompletableFuture}.
 */
public final class NativeEngineJava implements AutoCloseable {
    private final EngineBridge bridge;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public NativeEngineJava(File workDir, boolean lowMemory) {
        bridge = new EngineBridge(workDir, lowMemory);
    }

    public CompletableFuture<String> sha256(File file) {
        return CompletableFuture.supplyAsync(() -> bridge.sha256(file), executor);
    }

    public CompletableFuture<String> blake3(File file) {
        return CompletableFuture.supplyAsync(() -> bridge.blake3(file), executor);
    }

    public CompletableFuture<Long> resizeToJpeg(File input, File output, int maxSide, int quality) {
        return CompletableFuture.supplyAsync(() -> bridge.resizeToJpeg(input, output, maxSide, quality), executor);
    }

    public CompletableFuture<float[]> waveform(File file, int buckets) {
        return CompletableFuture.supplyAsync(() -> bridge.waveform(file, buckets), executor);
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        bridge.close();
    }
}
