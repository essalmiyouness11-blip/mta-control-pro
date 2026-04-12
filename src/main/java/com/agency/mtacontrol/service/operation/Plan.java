package com.agency.mtacontrol.service.operation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only preview of what an operation will do — produced by
 * {@code Operation.plan()} and rendered by the runner view before the
 * user confirms Execute.
 *
 * <p>Think "terraform plan" — a list of actions, optional warnings, cost
 * estimate, time estimate. The plan phase MUST have zero side effects so
 * users can review it safely.
 */
public class Plan {

    private final String summary;
    private final List<String> items;
    private final List<String> warnings;
    private final Duration estimatedTime;
    private final String estimatedCost;   // optional free-form cost string

    private Plan(Builder b) {
        this.summary = b.summary != null ? b.summary : "";
        this.items = b.items != null ? List.copyOf(b.items) : Collections.emptyList();
        this.warnings = b.warnings != null ? List.copyOf(b.warnings) : Collections.emptyList();
        this.estimatedTime = b.estimatedTime;
        this.estimatedCost = b.estimatedCost;
    }

    public String getSummary() { return summary; }
    public List<String> getItems() { return items; }
    public List<String> getWarnings() { return warnings; }
    public Duration getEstimatedTime() { return estimatedTime; }
    public String getEstimatedCost() { return estimatedCost; }

    public boolean hasWarnings() { return !warnings.isEmpty(); }
    public boolean isEmpty() { return items.isEmpty(); }

    public static Builder builder() { return new Builder(); }

    /** Quick factory for trivial plans with just a summary line. */
    public static Plan ofSummary(String summary) {
        return builder().summary(summary).build();
    }

    public static class Builder {
        private String summary;
        private List<String> items;
        private List<String> warnings;
        private Duration estimatedTime;
        private String estimatedCost;

        public Builder summary(String s) { this.summary = s; return this; }

        public Builder items(List<String> items) {
            this.items = items;
            return this;
        }

        public Builder addItem(String item) {
            if (this.items == null) this.items = new ArrayList<>();
            this.items.add(item);
            return this;
        }

        public Builder warnings(List<String> warnings) {
            this.warnings = warnings;
            return this;
        }

        public Builder addWarning(String warning) {
            if (this.warnings == null) this.warnings = new ArrayList<>();
            this.warnings.add(warning);
            return this;
        }

        public Builder estimatedTime(Duration d) { this.estimatedTime = d; return this; }
        public Builder estimatedCost(String c) { this.estimatedCost = c; return this; }

        public Plan build() { return new Plan(this); }
    }
}
