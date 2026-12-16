package io.github.alwaysbeginner.aiservicekit.stream;

import java.util.function.Consumer;

/**
 * A source of model tokens.
 *
 * <p>Deliberately a callback rather than something that returns a collection:
 * a real provider hands back tokens as they arrive, and an API that returns a
 * list would force the caller to buffer the whole reply before sending anything
 * — which is precisely the bug this demo is about.</p>
 */
public interface TokenSource {

    /**
     * Emit tokens to {@code onToken} as they are produced. Blocking; must return
     * promptly when the calling thread is interrupted.
     */
    void stream(String prompt, Consumer<String> onToken);
}
