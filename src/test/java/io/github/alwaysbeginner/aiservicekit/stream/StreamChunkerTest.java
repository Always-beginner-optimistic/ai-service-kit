package io.github.alwaysbeginner.aiservicekit.stream;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamChunkerTest {

    private static StreamProperties props(int flushChars, long intervalMs, int holdback) {
        return new StreamProperties(flushChars, intervalMs, holdback, 200, 0);
    }

    @Test
    void shortReplyIsSentWholeWithoutWaitingForTheHoldback() {
        StreamChunker chunker = new StreamChunker(props(128, 80, 12));

        assertTrue(chunker.accept("黄疸怎么办").isEmpty(),
                "两个触发条件都没满足，此时不该发出任何东西");

        List<String> out = chunker.finish();

        assertEquals(1, out.size());
        assertEquals("黄疸怎么办", out.get(0),
                "短于扣留窗口的回复没有任何可保护的后缀，整段发出");
    }

    @Test
    void nothingIsSentUntilASizeTriggerFires() {
        StreamChunker chunker = new StreamChunker(props(128, 10_000, 12));
        List<String> chunks = new ArrayList<>();

        // 21 个字：远没到刷新阈值，计时器也没动，所以什么都不该发出去。
        for (int i = 0; i < 21; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertTrue(chunks.isEmpty(), "两个条件都没触发");

        // 跨过 128 字，正好产出一块。
        for (int i = 0; i < 110; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertEquals(1, chunks.size());
        assertEquals(128 - 12, chunks.get(0).length(), "尾部扣留的那 12 个字没发出去");
    }

    @Test
    void anOpenCodeFenceIsNeverSplit() {
        StreamChunker chunker = new StreamChunker(props(16, 10_000, 4));
        String head = "观察要点如下：```text\n黄染范围  精神状态";

        List<String> out = new ArrayList<>(chunker.accept(head));
        assertEquals(1, out.size());
        assertEquals("观察要点如下：", out.get(0), "这一块在代码围栏之前就截断了");
        assertFalse(out.get(0).contains("黄染范围"));

        out.clear();
        out.addAll(chunker.accept("\n```"));
        assertTrue(String.join("", out).contains("黄染范围"), "围栏一闭合，体内的内容就能流出去");
    }

    @Test
    void finishReleasesEverythingStillHeld() {
        StreamChunker chunker = new StreamChunker(props(64, 10_000, 12));
        List<String> chunks = new ArrayList<>();

        for (int i = 0; i < 60; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertTrue(chunks.isEmpty(), "60 个字还没到 64 的阈值");

        for (int i = 0; i < 8; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        for (String chunk : chunker.finish()) {
            chunks.add(chunk);
        }

        assertEquals(68, String.join("", chunks).length(), "finish() 会把扣留的尾巴全部放出来");
        assertEquals(chunker.fullText(), String.join("", chunks));
    }

    @Test
    void intervalFlushSendsWhatIsBuffered() throws InterruptedException {
        StreamChunker chunker = new StreamChunker(props(1_000, 200, 5));

        for (int i = 0; i < 30; i++) {
            chunker.accept("字");
        }
        Thread.sleep(250);

        List<String> out = chunker.accept("再");
        assertEquals(1, out.size(), "尺寸条件永远不会触发，是时间条件把它推出去的");
        assertEquals(26, out.get(0).length(), "缓冲 31 个字，扣掉 5 字扣留");
    }

    @Test
    void aFenceThatOpensAndClosesInsideOneChunkDoesNotBlockIt() {
        StreamChunker chunker = new StreamChunker(props(8, 10_000, 2));
        List<String> out = chunker.accept("甲```code```乙丙丁戊");

        assertEquals(1, out.size(), "围栏已经闭合，缓冲区可以放行");
        assertTrue(out.get(0).length() > 0);
    }
}
