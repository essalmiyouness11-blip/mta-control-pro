package com.agency.mtacontrol.security.alerts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AlertRuleTest {

    @Test
    void defaultValuesAreSensible() {
        AlertRule rule = new AlertRule("r1", "Test", AlertRule.Type.FAILED_LOGIN_SPIKE);
        assertTrue(rule.isEnabled());
        assertEquals(5, rule.getThreshold());
        assertEquals(10, rule.getWindowMinutes());
        assertEquals(AlertRule.Severity.WARNING, rule.getSeverity());
        assertEquals(30, rule.getCooldownMinutes());
    }

    @Test
    void alertFiringPopulatesFromRule() {
        AlertRule rule = new AlertRule("r1", "Failed logins", AlertRule.Type.FAILED_LOGIN_SPIKE);
        rule.setSeverity(AlertRule.Severity.CRITICAL);
        AlertFiring firing = new AlertFiring(rule, "5 failed logins for alice", "alice", 5);

        assertEquals("r1", firing.getRuleId());
        assertEquals("Failed logins", firing.getRuleName());
        assertEquals(AlertRule.Severity.CRITICAL, firing.getSeverity());
        assertEquals("alice", firing.getSubjectUser());
        assertEquals(5, firing.getMatchCount());
        assertNotNull(firing.getId());
        assertNotNull(firing.getFiredAt());
    }
}
