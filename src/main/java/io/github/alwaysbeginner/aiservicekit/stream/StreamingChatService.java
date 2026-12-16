package io.github.alwaysbeginner.aiservicekit.stream;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Drives one SSE conversation from a bounded pool.
 *
 * <p>Why a separate pool: a servlet thread that stays parked for the whole
 * model call is the most expensive thing in the request path. With Tomcat's
 * 200 threads and 20 concurrent chats, holding a container thread per stream
 * starves every unrelated endpoint. This pool caps generation work at a known
 * number and pushes the overflow back to the caller with
 * {@link ThreadPoolExecutor.CallerRunsPolicy} instead of dropping it.</p>
 */
@Service
public class StreamingChatService {

    private static final Logger log = LoggerFactory.getLogger(StreamingChatService.class);

    private static final long EMITTER_TIMEOUT_MS = 120_000L;

    private final TokenSource tokenSource;
    private final StreamProperties props;
    private final ThreadPoolExecutor executor;

    public StreamingChatService(TokenSource tokenSource, StreamProperties props) {
        this.tokenSource = tokenSource;
        this.props = props;

        AtomicInteger seq = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(
                4,
                16,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(500),
                r -> {
                    Thread t = new Thread(r, "sse-" + seq.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
        this.executor.allowCoreThreadTimeOut(true);
    }

    public SseEmitter chat(String prompt) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);

        // Every completion path has to end the emitter exactly once; the client
        // may also disappear first, which is why the task checks the flag.
        AtomicInteger closed = new AtomicInteger();
        emitter.onCompletion(() -> closed.compareAndSet(0, 1));
        emitter.onTimeout(() -> {
            closed.compareAndSet(0, 1);
            emitter.complete();
        });
        emitter.onError(e -> {
            if (closed.compareAndSet(0, 1)) {
                log.debug("client went away before the reply finished", e);
            }
        });

        try {
            sendEvent(emitter, "start", "{\"session\":\"demo\"}");
        } catch (IOException e) {
            emitter.completeWithError(e);
            return emitter;
        }

        executor.execute(() -> generate(emitter, prompt, closed));
        return emitter;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private void generate(SseEmitter emitter, String prompt, AtomicInteger closed) {
        StreamChunker chunker = new StreamChunker(props);
        try {
            tokenSource.stream(prompt, token -> {
                if (closed.get() == 1) {
                    throw new GenerationCancelled();
                }
                try {
                    for (String chunk : chunker.accept(token)) {
                        sendEvent(emitter, "delta", payload(chunk));
                    }
                } catch (IOException e) {
                    // The client is gone; unwinding through the token source's
                    // own loop is the cheapest way to stop it making calls.
                    throw new GenerationCancelled(e);
                }
            });

            for (String chunk : chunker.finish()) {
                sendEvent(emitter, "delta", payload(chunk));
            }

            sendEvent(emitter, "done", "{\"chars\":" + chunker.fullText().length() + "}");
            closed.compareAndSet(0, 1);
            emitter.complete();
        } catch (GenerationCancelled e) {
            log.debug("generation cancelled after {} chars", chunker.fullText().length());
            closed.compareAndSet(0, 1);
            emitter.complete();
        } catch (IOException e) {
            log.debug("write failed, client disconnected", e);
            closed.compareAndSet(0, 1);
            emitter.completeWithError(e);
        } catch (RuntimeException e) {
            log.warn("generation failed", e);
            try {
                sendEvent(emitter, "error", "{\"message\":\"generation failed\"}");
            } catch (IOException ignored) {
                // the socket is already gone; nothing left to tell the client
            }
            closed.compareAndSet(0, 1);
            emitter.completeWithError(e);
        }
    }

    /** Thrown from the token callback to stop generation without logging an error. */
    static final class GenerationCancelled extends RuntimeException {
        GenerationCancelled() {
            super(null, null, false, false);
        }

        GenerationCancelled(Throwable cause) {
            super(null, cause, false, false);
        }
    }

    private void sendEvent(SseEmitter emitter, String name, String data) throws IOException {
        emitter.send(SseEmitter.event().name(name).data(data));
    }

    /**
     * JSON-escape by hand: the payload is one short string and pulling Jackson
     * into the hot loop buys nothing.
     */
    private String payload(String chunk) {
        StringBuilder sb = new StringBuilder(chunk.length() + 16);
        sb.append("{\"text\":\"");
        for (int i = 0; i < chunk.length(); i++) {
            char c = chunk.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append("\"}").toString();
    }
}
