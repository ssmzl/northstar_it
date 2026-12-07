package com.northstar.it.common.integration;

import com.northstar.it.common.integration.dto.SseLine;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Python SSE 流句柄：后台线程按行解析并回调，关闭即取消上游读取。
 */
public final class ChatStreamHandle implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamHandle.class);

    private static final String DEFAULT_EVENT = "message";

    private final Stream<String> lines;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final CountDownLatch finished = new CountDownLatch(1);
    private final Thread worker;

    ChatStreamHandle(Stream<String> lines, Consumer<SseLine> onEvent) {
        this.lines = lines;
        this.worker = new Thread(() -> pump(onEvent), "python-sse-reader");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    private void pump(Consumer<SseLine> onEvent) {
        String event = DEFAULT_EVENT;
        StringBuilder data = new StringBuilder();
        try {
            for (String line : (Iterable<String>) lines::iterator) {
                if (closed.get()) {
                    break;
                }
                if (line.isEmpty()) {
                    dispatch(onEvent, event, data);
                    event = DEFAULT_EVENT;
                    data.setLength(0);
                } else if (line.startsWith("event:")) {
                    event = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(line.substring("data:".length()).trim());
                }
            }
            if (!closed.get()) {
                dispatch(onEvent, event, data);
            }
        } catch (RuntimeException ex) {
            if (!closed.get()) {
                log.warn("读取 Python SSE 流失败 error={}", ex.getClass().getSimpleName());
            }
        } finally {
            closeQuietly();
            finished.countDown();
        }
    }

    private void dispatch(Consumer<SseLine> onEvent, String event, StringBuilder data) {
        if (data.length() == 0) {
            return;
        }
        String name = event == null || event.isBlank() ? DEFAULT_EVENT : event;
        onEvent.accept(new SseLine(name, data.toString()));
    }

    private void closeQuietly() {
        try {
            lines.close();
        } catch (RuntimeException ex) {
            log.debug("关闭 Python SSE 流失败 error={}", ex.getClass().getSimpleName());
        }
    }

    /**
     * 等待读取线程结束（用于测试与优雅关闭），超时返回 false。
     */
    public boolean await(Duration timeout) {
        try {
            return finished.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean isClosed() {
        return closed.get();
    }

    /**
     * 取消上游：关闭底层流并中断读取线程，避免客户端断开后线程空转。
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        closeQuietly();
        worker.interrupt();
    }
}
