package io.github.alwaysbeginner.aiservicekit.stream;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides when a growing model reply becomes an SSE chunk.
 *
 * <p>Two triggers, whichever fires first:</p>
 * <ul>
 *   <li><b>size</b> — {@code flushChars} characters are buffered;</li>
 *   <li><b>time</b> — {@code flushIntervalMs} passed since the previous chunk.</li>
 * </ul>
 *
 * <p>The time trigger is what keeps a slow model feeling alive: without it a
 * 200-character reply at 15ms per token shows nothing for three seconds and
 * then dumps everything at once.</p>
 *
 * <p>Two things are never split across a chunk boundary:</p>
 * <ul>
 *   <li>an <b>open code fence</b> — everything from the opening ``` is held back
 *       until the closing fence arrives, so an incrementally rendering client
 *       never shows half a code block;</li>
 *   <li>the last {@code holdbackChars} characters — cheap insurance against
 *       cutting through a Markdown link or an inline span.</li>
 * </ul>
 *
 * <p>No Spring, no I/O: the rules are unit-testable without a server.</p>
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
     * Append freshly generated text and return whatever is safe to send now.
     * An empty list means "keep buffering".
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
     * Flush whatever is left: the stream is over, so a half-open fence is no
     * longer worth waiting for.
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
     * How far into the buffer a chunk may reach right now.
     *
     * <p>Inside an open fence the limit is the fence itself. Otherwise it is the
     * buffer minus the holdback window — unless the holdback would swallow the
     * whole buffer, in which case there is nothing left to protect and all of it
     * goes. Without that second rule a five-character reply would sit in the
     * buffer until {@link #finish()}, because the holdback would always cover it.
     * The rule only applies once a trigger has fired; between triggers nothing
     * is sent at all.</p>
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
     * Start index of the last unterminated ``` fence, or -1 when every fence in
     * the buffer is closed.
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
