package com.agency.mtacontrol.model;

import java.time.Instant;

/**
 * Mixin interface for shared org-level resources that should track
 * "who changed me last, and when". Implemented by {@link CloudAccountData},
 * {@link Credentials}, and manual server entries so admins can see
 * attribution in resource list UIs without grepping the audit log.
 *
 * <p>Fields are auto-stamped by {@link com.agency.mtacontrol.security.VaultService}
 * on save when the implementing class opts in via {@link #shouldAutoStamp()}.
 * Models implement this by adding two nullable fields — backward-compatible
 * with existing vault files because Jackson's {@code @JsonIgnoreProperties(ignoreUnknown)}
 * already covers missing fields.
 */
public interface RevisionInfo {

    /** Username of the last person to modify this resource. Null on legacy rows. */
    String getLastModifiedBy();
    void setLastModifiedBy(String username);

    /** Timestamp of the last modification. Null on legacy rows. */
    Instant getLastModifiedAt();
    void setLastModifiedAt(Instant at);

    /** Short revision counter for optimistic-concurrency within the vault. 0 on legacy. */
    default long getRevision() { return 0; }
    default void setRevision(long revision) { /* optional override */ }

    /** Whether to include this record in the auto-stamp sweep. */
    default boolean shouldAutoStamp() { return true; }

    /**
     * Apply a stamp. Call from VaultService on save, or manually after
     * a known mutation. Safe to call repeatedly.
     */
    default void stamp(String username) {
        setLastModifiedBy(username);
        setLastModifiedAt(Instant.now());
        setRevision(getRevision() + 1);
    }
}
