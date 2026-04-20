package com.agency.mtacontrol.security.alerts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Record of a rule that fired — persisted so admins can see alert history
 * and the engine can enforce cooldowns across restarts.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AlertFiring {

    private String id = UUID.randomUUID().toString();
    private String ruleId;
    private String ruleName;
    private AlertRule.Severity severity;
    private Instant firedAt = Instant.now();

    /** Human-readable summary — what matched, by whom, how many, etc. */
    private String summary;
    /** Optional — implicated user if the rule is user-scoped. */
    private String subjectUser;
    /** Optional — count of matching audit entries that triggered the fire. */
    private int matchCount;

    public AlertFiring() {}

    public AlertFiring(AlertRule rule, String summary, String subjectUser, int matchCount) {
        this.ruleId = rule.getId();
        this.ruleName = rule.getName();
        this.severity = rule.getSeverity();
        this.summary = summary;
        this.subjectUser = subjectUser;
        this.matchCount = matchCount;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }

    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }

    public AlertRule.Severity getSeverity() { return severity; }
    public void setSeverity(AlertRule.Severity severity) { this.severity = severity; }

    public Instant getFiredAt() { return firedAt; }
    public void setFiredAt(Instant firedAt) { this.firedAt = firedAt; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getSubjectUser() { return subjectUser; }
    public void setSubjectUser(String subjectUser) { this.subjectUser = subjectUser; }

    public int getMatchCount() { return matchCount; }
    public void setMatchCount(int matchCount) { this.matchCount = matchCount; }
}
