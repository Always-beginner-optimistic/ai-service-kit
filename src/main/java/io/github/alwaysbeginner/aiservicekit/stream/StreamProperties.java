package io.github.alwaysbeginner.aiservicekit.stream;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 流式响应分块的配置项。
 *
 * <p>这几个数字是照着真实模型输出调出来的：事件太小会浪费带宽、让前端不停重绘；
 * 太大则会让回复看起来卡住了。</p>
 *
 * @param flushChars      攒够这么多字符就发一块
 * @param flushIntervalMs 距上次发送超过这么久也发一块
 * @param holdbackChars   末尾扣住不发，防止把代码围栏或行内代码切成两半
 * @param maxTokens       假模型的最大输出长度
 * @param tokenDelayMs    假模型每个 token 的模拟延迟
 */
@ConfigurationProperties(prefix = "demo.stream")
public record StreamProperties(
        @DefaultValue("128") int flushChars,
        @DefaultValue("80") long flushIntervalMs,
        @DefaultValue("12") int holdbackChars,
        @DefaultValue("200") int maxTokens,
        @DefaultValue("15") long tokenDelayMs
) {

    public StreamProperties {
        if (flushChars <= holdbackChars) {
            throw new IllegalArgumentException("flushChars 必须大于 holdbackChars，否则永远发不出去一块");
        }
    }
}
