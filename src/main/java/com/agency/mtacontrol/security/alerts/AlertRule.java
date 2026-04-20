package com.agency.mtacontrol.security.alerts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Definition of an alert rule evaluated by {@link AlertRuleEngine}. Three
 * built-in types ship as defaults; future rule types can be added by
 * extending {@link Type}.
 *
 * <p>Rules are evaluated against the most recent audit log window. When a
 * rule's condition fires, a notification is written to all admins' inboxes
 * via {@link com.agency.mtacontrol.service.notifications.UserNotificationService}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AlertRule {

    public enum Type {
        /** More than {@code threshold} failed login attempts within {@code windowMinutes}. */
        FAILED_LOGIN_SPIKE,
        /** Any destructive action (DELETE, REMOVE, REVOKE, TERMINATE) outside {@code businessStartHour}-{@code businessEndHour}. */
        AFTER_HOURS_DESTRUCTIVE,
        /** Any single user performs more than {@code threshold} actions within {@code windowMinutes}. */
        USER_RATE_ANOMALY
    }

    public enum Severity { INFO, WARNING, CRITICAL }

    private String id;
    private String name;
    private String description;
    private Type type;
    private Severity severity = Severity.WARNING;
    private boolean enabled = true;

    // Parameters — interpretation depends on {@link #type}
    private int threshold = 5;
    private int windowMinutes = 10;
    private int businessStartHour = 9;   // local time
    private int businessEndHour = 18;    // local time

    /** Cooldown so a rule can't spam-fire — suppress re-fire within N minutes. */
    private int cooldownMinutes = 30;

    public AlertRule() {}

    public AlertRule(String id, String name, Type type) {
        this.id = id;
        this.name = name;
        this.type = type;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Type getType() { return type; }
    public void setType(Type type) { this.type = type; }

    public Severity getSeverity() { return severity; }
    public void setSeverity(Severity severity) { this.severity = severity; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public int getThreshold() { return threshold; }
    public void setThreshold(int threshold) { this.threshold = threshold; }

    public int getWindowMinutes() { return windowMinutes; }
    public void setWindowMinutes(int windowMinutes) { this.windowMinutes = windowMinutes; }

    public int getBusinessStartHour() { return businessStartHour; }
    public void setBusinessStartHour(int h) { this.businessStartHour = h; }

    public int getBusinessEndHour() { return businessEndHour; }
    public void setBusinessEndHour(int h) { this.businessEndHour = h; }

    public int getCooldownMinutes() { return cooldownMinutes; }
    public void setCooldownMinutes(int cooldownMinutes) { this.cooldownMinutes = cooldownMinutes; }
}
