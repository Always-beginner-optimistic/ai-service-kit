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
                "neither trigger has fired yet, so nothing may go out");

        List<String> out = chunker.finish();

        assertEquals(1, out.size());
        assertEquals("黄疸怎么办", out.get(0),
                "a reply shorter than the holdback window has nothing to protect");
    }

    @Test
    void nothingIsSentUntilASizeTriggerFires() {
        StreamChunker chunker = new StreamChunker(props(128, 10_000, 12));
        List<String> chunks = new ArrayList<>();

        // 21 characters: past the fast path, far below the flush threshold, and
        // the clock has not moved, so nothing may be sent yet.
        for (int i = 0; i < 21; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertTrue(chunks.isEmpty(), "below both triggers");

        // Crossing 128 characters produces exactly one chunk.
        for (int i = 0; i < 110; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertEquals(1, chunks.size());
        assertEquals(128 - 12, chunks.get(0).length(), "the holdback tail is withheld");
    }

    @Test
    void anOpenCodeFenceIsNeverSplit() {
        StreamChunker chunker = new StreamChunker(props(16, 10_000, 4));
        String head = "观察要点如下：```text\n黄染范围  精神状态";

        List<String> out = new ArrayList<>(chunker.accept(head));
        assertEquals(1, out.size());
        assertEquals("观察要点如下：", out.get(0), "the chunk stops right before the opening fence");
        assertFalse(out.get(0).contains("黄染范围"));

        out.clear();
        out.addAll(chunker.accept("\n```"));
        assertTrue(String.join("", out).contains("黄染范围"), "once the fence closes the body flows");
    }

    @Test
    void finishReleasesEverythingStillHeld() {
        StreamChunker chunker = new StreamChunker(props(64, 10_000, 12));
        List<String> chunks = new ArrayList<>();

        for (int i = 0; i < 60; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        assertTrue(chunks.isEmpty(), "60 characters is under the 64 threshold");

        for (int i = 0; i < 8; i++) {
            chunks.addAll(chunker.accept("字"));
        }
        for (String chunk : chunker.finish()) {
            chunks.add(chunk);
        }

        assertEquals(68, String.join("", chunks).length(), "finish() releases the withheld tail");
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
        assertEquals(1, out.size(), "the time trigger fires though the size trigger never will");
        assertEquals(26, out.get(0).length(), "31 buffered minus the 5-character holdback");
    }

    @Test
    void aFenceThatOpensAndClosesInsideOneChunkDoesNotBlockIt() {
        StreamChunker chunker = new StreamChunker(props(8, 10_000, 2));
        List<String> out = chunker.accept("甲```code```乙丙丁戊");

        assertEquals(1, out.size(), "the fence is already closed, so the buffer may flow");
        assertTrue(out.get(0).length() > 0);
    }
}
