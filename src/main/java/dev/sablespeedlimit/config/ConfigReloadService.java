package dev.sablespeedlimit.config;

import dev.sablespeedlimit.dimension.DimensionProfileResolver;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Rules;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static java.nio.file.StandardWatchEventKinds.OVERFLOW;

/** 每次逻辑服启动创建一个会话。启动后只有文件线程访问目录，只有 Pre 刻发布快照。 */
final class ConfigReloadService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigReloadService.class);
    private static final long QUIET_NANOS = Duration.ofMillis(300).toNanos();
    private static final long CHECK_NANOS = Duration.ofSeconds(2).toNanos();

    private final Path directory;
    private final DimensionProfileLoader loader;
    private final DimensionProfileResolver resolver = new DimensionProfileResolver();
    private final Thread worker;
    private volatile boolean closed;

    // 请求和候选受实例锁保护；文件 I/O 和解析不持锁。
    private record Request(long sequence, SpeedLimitConfig main, long changedAt) {}
    private Request requested;
    private long processed;
    private Rules ready;

    // 启动扫描后归文件线程独占。
    private Map<Path, String> lastSources;
    private String lastError;

    ConfigReloadService(Path directory, SpeedLimitConfig main) {
        this.directory = directory;
        loader = new DimensionProfileLoader(directory);
        requested = new Request(0, main, System.nanoTime());
        try {
            publish(scan(main));
        } catch (IOException | RuntimeException error) {
            report(error, "using main profile only");
            publish(new Rules(main, Map.of()));
        }
        worker = Thread.ofPlatform().daemon().name("sable-speed-limit-config").start(this::watch);
    }

    DimensionProfileResolver.Resolution resolve(String id) {
        return resolver.resolve(id);
    }

    synchronized Optional<Status> status(String id) {
        return closed ? Optional.empty() : Optional.of(resolver.status(id));
    }

    synchronized void updateMain(SpeedLimitConfig main) {
        requested = new Request(requested.sequence() + 1, main, System.nanoTime());
        ready = null;
    }

    /** 命令和文件通知共用请求序号，保留已经收到、尚未发布的主配置。 */
    synchronized boolean requestReload() {
        if (closed) {
            return false;
        }
        updateMain(requested.main());
        return true;
    }

    synchronized boolean reloadPending() {
        return requested.sequence() != processed || ready != null;
    }

    private synchronized Request dueRequest() {
        if (requested.sequence() == processed || System.nanoTime() - requested.changedAt() < QUIET_NANOS) {
            return null;
        }
        return requested;
    }

    private synchronized void finish(Request request, Rules candidate) {
        if (!closed && request.sequence() == requested.sequence()) {
            processed = request.sequence();
            ready = candidate;
        }
    }

    synchronized boolean applyPending() {
        if (ready == null || closed) {
            return false;
        }
        Rules candidate = ready;
        ready = null;
        return publish(candidate);
    }

    private boolean publish(Rules candidate) {
        boolean changed = resolver.reload(candidate);
        LOGGER.info("Active speed rules: {}; {} dimension overrides", candidate.main(), candidate.overrides().size());
        return changed;
    }

    private Rules scan(SpeedLimitConfig main) throws IOException {
        // 目录 I/O 失败时留空，确保下次内容检查会重试；冲突则等文件真正改变。
        lastSources = null;
        lastSources = loader.readSources();
        Rules rules = new Rules(main, loader.parse(lastSources));
        lastError = null;
        return rules;
    }

    private void processChanges(WatchService watcher) {
        Request request = dueRequest();
        if (request == null) {
            return;
        }
        try {
            Rules candidate = scan(request.main());
            drainEvents(watcher);
            finish(request, candidate);
        } catch (IOException | RuntimeException error) {
            report(error, "keeping previous snapshot");
            finish(request, null);
        }
    }

    private WatchService openWatcher() {
        try {
            return directory.getFileSystem().newWatchService();
        } catch (IOException | UnsupportedOperationException error) {
            LOGGER.warn("Cannot watch {}; using 2s content checks", directory, error);
            return null;
        }
    }

    private void drainEvents(WatchService watcher) {
        if (watcher == null) {
            return;
        }
        WatchKey key;
        while ((key = watcher.poll()) != null) {
            boolean changed = key.pollEvents().stream().anyMatch(event -> event.kind() == OVERFLOW
                    || event.context() instanceof Path path && DimensionProfileLoader.isRuleFile(path));
            if (!key.reset() || changed) {
                requestReload();
            }
        }
    }

    private void watch() {
        try (WatchService watcher = openWatcher()) {
            WatchKey key = null;
            long nextCheck = System.nanoTime();
            while (!closed) {
                try {
                    drainEvents(watcher);
                    long now = System.nanoTime();
                    if (now - nextCheck >= 0) {
                        nextCheck = now + CHECK_NANOS;
                        if (!loader.readSources().equals(lastSources)) {
                            requestReload();
                        }
                        if (watcher != null && (key == null || !key.isValid())) {
                            key = directory.register(watcher, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY);
                        }
                    }
                    processChanges(watcher);
                } catch (IOException | RuntimeException error) {
                    report(error, "keeping previous snapshot");
                }
                Thread.sleep(50);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException error) {
            LOGGER.error("Cannot close watcher for {}", directory, error);
        }
    }

    private void report(Exception error, String fallback) {
        if (!error.toString().equals(lastError)) {
            lastError = error.toString();
            LOGGER.error("Cannot load {}: {}; {}", directory, lastError, fallback);
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            ready = null;
        }
        worker.interrupt();
        try {
            if (!worker.join(Duration.ofSeconds(2))) {
                LOGGER.warn("Config reader still stopping for {}", directory);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
