package io.github.alwaysbeginner.aiservicekit.stream;

import java.util.ArrayList;
import java.util.List;

/**
 * 决定「缓冲区里攒到多少才发一次 SSE 事件」。
 *
 * <p>两个触发条件，谁先到算谁：</p>
 * <ul>
 *   <li><b>字符数</b> —— 攒够 {@code flushChars} 个字符；</li>
 *   <li><b>时间</b> —— 距上次发送超过 {@code flushIntervalMs} 毫秒。</li>
 * </ul>
 *
 * <p>时间触发是必须的。只有字符触发的话，一个慢模型按 15ms/token 生成 200 字的
 * 回复，前 3 秒界面一动不动，然后一次性糊满——用户会以为卡死了。</p>
 *
 * <p>有两样东西绝不跨块切断：</p>
 * <ul>
 *   <li><b>未闭合的代码围栏</b> —— 从 ``` 开始的内容全部扣住，等闭合再发，
 *       否则增量渲染的前端会显示半个代码块；</li>
 *   <li>末尾 {@code holdbackChars} 个字符 —— 便宜的保险，防止切断 Markdown
 *       链接或行内代码。</li>
 * </ul>
 *
 * <p>没有 Spring、没有 IO：规则可以脱离服务端做单元测试。</p>
 */
public final class StreamChunker {

    private final int flushChars;
    private final long flushIntervalMs;
    private final int holdbackChars;

    private final StringBuilder buffer = new StringBuilder();
    private int sentUpTo;
    private long lastFlushAtNanos;

    public StreamChunker(StreamProperties props) {
        this.flushChars = props.flushChars();
        this.flushIntervalMs = props.flushIntervalMs();
        this.holdbackChars = props.holdbackChars();
        this.lastFlushAtNanos = System.nanoTime();
    }

    /**
     * 追加新生成的文本，返回此刻可以安全发出的内容。
     * 返回空列表表示「继续攒着」。
     */
    public List<String> accept(String delta) {
        List<String> out = new ArrayList<>(1);
        if (delta == null || delta.isEmpty()) {
            return out;
        }
        buffer.append(delta);

        int pending = buffer.length() - sentUpTo;
        boolean sizeReached = pending >= flushChars;
        boolean timeReached = elapsedMs() >= flushIntervalMs;

        if (!sizeReached && !timeReached) {
            return out;
        }

        int end = sendableEnd();
        if (end > sentUpTo) {
            out.add(buffer.substring(sentUpTo, end));
            sentUpTo = end;
        }
        lastFlushAtNanos = System.nanoTime();
        return out;
    }

    /**
     * 冲刷剩余内容：流已经结束，未闭合的围栏也不值得再等了。
     */
    public List<String> finish() {
        List<String> out = new ArrayList<>(1);
        if (buffer.length() > sentUpTo) {
            out.add(buffer.substring(sentUpTo));
            sentUpTo = buffer.length();
        }
        lastFlushAtNanos = System.nanoTime();
        return out;
    }

    public String fullText() {
        return buffer.toString();
    }

    /**
     * 这一块最远能发到缓冲区里的哪个位置。
     *
     * <p>在未闭合的代码围栏里，上限就是围栏起点。否则上限是「缓冲区长度减去持有窗口」
     * ——除非持有窗口会把整个缓冲区都吞掉，那说明已经没有尾巴需要保护，就整段发出去。
     * 没有这条规则，一句 5 个字的回复会一直卡到流结束，因为持有窗口永远覆盖它。
     * 这条规则只在触发条件已经满足后才生效；两个触发都没到时，一个字符也不发。</p>
     */
    private int sendableEnd() {
        int fenceStart = openFenceStart();
        if (fenceStart >= 0) {
            return Math.max(sentUpTo, fenceStart);
        }
        int pending = buffer.length() - sentUpTo;
        if (pending <= holdbackChars) {
            return buffer.length();
        }
        return buffer.length() - holdbackChars;
    }

    /**
     * 最后一个未闭合 ``` 的起始下标；缓冲区里所有围栏都闭合了就返回 -1。
     */
    private int openFenceStart() {
        int last = buffer.lastIndexOf("```");
        if (last < 0) {
            return -1;
        }
        int count = 0;
        int idx = 0;
        while (true) {
            int hit = buffer.indexOf("```", idx);
            if (hit < 0) {
                break;
            }
            count++;
            idx = hit + 3;
        }
        return count % 2 == 1 ? last : -1;
    }

    private long elapsedMs() {
        return (System.nanoTime() - lastFlushAtNanos) / 1_000_000L;
    }
}
