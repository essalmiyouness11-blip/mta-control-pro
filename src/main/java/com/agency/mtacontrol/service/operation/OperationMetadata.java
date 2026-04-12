package com.agency.mtacontrol.service.operation;

import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

/**
 * Static metadata describing an {@link Operation}. Used by
 * {@code OperationRunnerView} to build the header, confirmation prompt,
 * category accent color, and action-bar label without the UI knowing
 * anything specific about the operation's domain.
 */
public class OperationMetadata {

    /** Risk/confirmation level — drives button styling and confirmation dialogs. */
    public enum Danger {
        /** Safe read-only (no side effects). No confirmation needed. */
        SAFE,
        /** Normal write op. Single confirmation via button click. */
        NORMAL,
        /** Modifies infrastructure. Requires explicit confirmation dialog. */
        CAUTION,
        /** Destroys resources or data. Requires typed confirmation ("CONFIRM"). */
        DESTRUCTIVE
    }

    private final String title;
    private final String description;
    private final String category;          // e.g. "aws" — drives accent color lookup
    private final Ikon icon;
    private final Danger danger;
    private final String actionLabel;       // e.g. "Release IPs" — button text
    private final String planLabel;         // e.g. "Preview" — plan-button text

    private OperationMetadata(Builder b) {
        this.title = b.title != null ? b.title : "Operation";
        this.description = b.description;
        this.category = b.category != null ? b.category : "general";
        this.icon = b.icon != null ? b.icon : FontAwesomeSolid.BOLT;
        this.danger = b.danger != null ? b.danger : Danger.NORMAL;
        this.actionLabel = b.actionLabel != null ? b.actionLabel : "Execute";
        this.planLabel = b.planLabel != null ? b.planLabel : "Preview";
    }

    // ==================== Accessors ====================

    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getCategory() { return category; }
    public Ikon getIcon() { return icon; }
    public Danger getDanger() { return danger; }
    public String getActionLabel() { return actionLabel; }
    public String getPlanLabel() { return planLabel; }

    public static Builder builder() { return new Builder(); }

    public static class Builder {
        private String title;
        private String description;
        private String category;
        private Ikon icon;
        private Danger danger;
        private String actionLabel;
        private String planLabel;

        public Builder title(String v) { this.title = v; return this; }
        public Builder description(String v) { this.description = v; return this; }
        public Builder category(String v) { this.category = v; return this; }
        public Builder icon(Ikon v) { this.icon = v; return this; }
        public Builder danger(Danger v) { this.danger = v; return this; }
        public Builder actionLabel(String v) { this.actionLabel = v; return this; }
        public Builder planLabel(String v) { this.planLabel = v; return this; }

        public OperationMetadata build() { return new OperationMetadata(this); }
    }
}
