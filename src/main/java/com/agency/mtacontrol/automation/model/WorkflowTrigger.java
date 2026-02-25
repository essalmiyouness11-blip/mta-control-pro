package com.agency.mtacontrol.automation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Represents a workflow trigger configuration.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkflowTrigger {

    private TriggerType type;
    private String cronExpression;
    private String eventType;
    private String webhookPath;
    private String timezone = "UTC";
    private boolean active = true;

    // Runtime state
    private transient Instant nextRunAt;
    private transient Instant lastTriggeredAt;

    public WorkflowTrigger() {
    }

    public static WorkflowTrigger manual() {
        WorkflowTrigger trigger = new WorkflowTrigger();
        trigger.setType(TriggerType.MANUAL);
        return trigger;
    }

    public static WorkflowTrigger scheduled(String cronExpression) {
        WorkflowTrigger trigger = new WorkflowTrigger();
        trigger.setType(TriggerType.SCHEDULED);
        trigger.setCronExpression(cronExpression);
        return trigger;
    }

    public static WorkflowTrigger event(String eventType) {
        WorkflowTrigger trigger = new WorkflowTrigger();
        trigger.setType(TriggerType.EVENT);
        trigger.setEventType(eventType);
        return trigger;
    }

    public static WorkflowTrigger webhook(String path) {
        WorkflowTrigger trigger = new WorkflowTrigger();
        trigger.setType(TriggerType.WEBHOOK);
        trigger.setWebhookPath(path);
        return trigger;
    }

    public TriggerType getType() {
        return type;
    }

    public void setType(TriggerType type) {
        this.type = type;
    }

    public String getCronExpression() {
        return cronExpression;
    }

    public void setCronExpression(String cronExpression) {
        this.cronExpression = cronExpression;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getWebhookPath() {
        return webhookPath;
    }

    public void setWebhookPath(String webhookPath) {
        this.webhookPath = webhookPath;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public void setNextRunAt(Instant nextRunAt) {
        this.nextRunAt = nextRunAt;
    }

    public Instant getLastTriggeredAt() {
        return lastTriggeredAt;
    }

    public void setLastTriggeredAt(Instant lastTriggeredAt) {
        this.lastTriggeredAt = lastTriggeredAt;
    }

    public enum TriggerType {
        MANUAL("Manual", "Run workflow manually"),
        SCHEDULED("Scheduled", "Run on a schedule (cron)"),
        EVENT("Event", "Run when an event occurs"),
        WEBHOOK("Webhook", "Run via HTTP webhook");

        private final String displayName;
        private final String description;

        TriggerType(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }
    }

    @Override
    public String toString() {
        return switch (type) {
            case MANUAL -> "Manual trigger";
            case SCHEDULED -> "Scheduled: " + cronExpression;
            case EVENT -> "Event: " + eventType;
            case WEBHOOK -> "Webhook: " + webhookPath;
        };
    }
}
