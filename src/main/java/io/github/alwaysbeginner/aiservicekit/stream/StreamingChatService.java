package io.github.alwaysbeginner.aiservicekit.stream;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 用一条有界线程池驱动一次 SSE 对话。
 *
 * <p>为什么要有独立的池：Servlet 线程在整个模型调用期间被占着，是请求路径上最贵的
 * 资源。Tomcat 默认 200 个线程，20 个人同时聊天就让每个无关接口都少了 10% 的容量。
 * 这个池把生成任务限制在已知数量内，队列满时用
 * {@link ThreadPoolExecutor.CallerRunsPolicy} 把溢出推回调用方，而不是丢弃。</p>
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

        // 每条结束路径都必须恰好结束 emitter 一次；客户端也可能先一步消失，
        // 所以任务里每一轮都要检查这个标志。
        AtomicInteger closed = new AtomicInteger();
        emitter.onCompletion(() -> closed.compareAndSet(0, 1));
        emitter.onTimeout(() -> {
            closed.compareAndSet(0, 1);
            emitter.complete();
        });
        emitter.onError(e -> {
            if (closed.compareAndSet(0, 1)) {
                log.debug("客户端在回复结束前离开了", e);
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
                    // 客户端已经走了。沿着 token 源自己的循环往上抛，
                    // 是让它停止继续调用模型最便宜的办法。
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
            log.debug("生成在 {} 个字符处被取消", chunker.fullText().length());
            closed.compareAndSet(0, 1);
            emitter.complete();
        } catch (IOException e) {
            log.debug("写入失败，客户端已断开", e);
            closed.compareAndSet(0, 1);
            emitter.completeWithError(e);
        } catch (RuntimeException e) {
            log.warn("生成失败", e);
            try {
                sendEvent(emitter, "error", "{\"message\":\"generation failed\"}");
            } catch (IOException ignored) {
                // socket 已经没了，没什么可以再告诉客户端的
            }
            closed.compareAndSet(0, 1);
            emitter.completeWithError(e);
        }
    }

    /**
     * 从 token 回调里抛出，用来终止生成，且不打日志。
     * 不打印堆栈：这是正常业务流，不是异常。
     */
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
     * 手写 JSON 转义：载荷就是一串短字符串，把 Jackson 拉进热循环没有收益。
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
