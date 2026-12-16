package io.github.alwaysbeginner.aiservicekit.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Fake model: splits a canned answer into two-character pseudo-tokens and sleeps
 * between them, which is close enough to a real provider for latency, chunking
 * and cancellation to be visible end to end.
 *
 * <p>Swap this bean for a provider adapter; nothing else has to change.</p>
 */
@Component
public class CannedTokenSource implements TokenSource {

    private static final Logger log = LoggerFactory.getLogger(CannedTokenSource.class);

    private static final String CANNED_REPLY = """
            感谢您的咨询。新生儿黄疸分为生理性和病理性两种。
            生理性黄疸一般在出生后两到三天出现，四到五天达到高峰，七到十天逐渐消退。
            如果宝宝在出生后二十四小时内就出现黄疸，或者黄疸程度重、进展快，建议尽快就医。
            ```text
            观察要点：黄染范围  精神状态  吃奶情况  大小便颜色
            ```
            以上内容仅供参考，具体请遵循儿科医生的诊断。
            """;

    private static final String REFUND_REPLY =
            "退款需要在订单详情页提交申请，审核通过后原路退回，一般一到三个工作日到账。";

    private final StreamProperties props;

    public CannedTokenSource(StreamProperties props) {
        this.props = props;
    }

    @Override
    public void stream(String prompt, Consumer<String> onToken) {
        String text = prompt != null && prompt.contains("退款") ? REFUND_REPLY : CANNED_REPLY;
        int cap = Math.min(text.length(), props.maxTokens() * 2);

        for (int i = 0; i < cap; i += 2) {
            if (Thread.currentThread().isInterrupted()) {
                log.debug("token source interrupted after {} characters", i);
                return;
            }
            try {
                Thread.sleep(props.tokenDelayMs() + ThreadLocalRandom.current().nextLong(5, 20));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            onToken.accept(text.substring(i, Math.min(i + 2, cap)));
        }
    }
}
