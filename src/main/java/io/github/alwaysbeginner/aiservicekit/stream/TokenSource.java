package io.github.alwaysbeginner.aiservicekit.stream;

import java.util.function.Consumer;

/**
 * 模型 token 的来源。
 *
 * <p>刻意做成回调式，而不是返回一个集合：真实 provider 是边生成边把 token
 * 交回来的，一个返回 List 的接口会强迫调用方先把整段回复缓冲完才发第一个字节
 * ——那正是这个 demo 要避免的 bug。</p>
 */
public interface TokenSource {

    /**
     * 边生成边把 token 交给 {@code onToken}。阻塞方法；调用线程被中断时应尽快返回。
     */
    void stream(String prompt, Consumer<String> onToken);
}
