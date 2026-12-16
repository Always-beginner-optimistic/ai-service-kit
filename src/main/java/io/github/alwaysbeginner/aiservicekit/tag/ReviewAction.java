package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * What one review action does to the three places a tag can live.
 *
 * <p>The three actions are not symmetric, and that asymmetry is the whole
 * point: approving grows the dictionary, rejecting must not touch the user's
 * existing tags, and merging has to retire the source word without orphaning
 * whoever was described with it.</p>
 */
public enum ReviewAction {
    /** Write to dictionary, update use_count, re-run pending suggestions. */
    APPROVE,
    /** Change the pending row's status only. User tags stay as they were. */
    REJECT,
    /** Replace target tags with the canonical one, logically delete the source. */
    MERGE
}
