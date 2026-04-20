package com.agency.mtacontrol.security.alerts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AlertRuleEngineTest {

    @Test
    void engineHasDefaultRulesAfterStart(@TempDir Path tmp) {
        AlertRuleEngine engine = AlertRuleEngine.get();
        engine.start(tmp, null);
        try {
            List<AlertRule> rules = engine.getRules();
            assertFalse(rules.isEmpty(), "Engine should ship with default rules");
            assertTrue(rules.stream().anyMatch(r -> r.getType() == AlertRule.Type.FAILED_LOGIN_SPIKE));
            assertTrue(rules.stream().anyMatch(r -> r.getType() == AlertRule.Type.AFTER_HOURS_DESTRUCTIVE));
            assertTrue(rules.stream().anyMatch(r -> r.getType() == AlertRule.Type.USER_RATE_ANOMALY));
        } finally {
            engine.stop();
        }
    }

    @Test
    void getRecentFiringsReturnsEmptyWhenNoFireHistory(@TempDir Path tmp) {
        AlertRuleEngine engine = AlertRuleEngine.get();
        engine.start(tmp, null);
        try {
            assertTrue(engine.getRecentFirings(10).isEmpty());
        } finally {
            engine.stop();
        }
    }

    @Test
    void defaultRulesAreEnabled(@TempDir Path tmp) {
        AlertRuleEngine engine = AlertRuleEngine.get();
        engine.start(tmp, null);
        try {
            for (AlertRule rule : engine.getRules()) {
                assertTrue(rule.isEnabled(), "Default rule '" + rule.getName() + "' should be enabled");
                assertNotNull(rule.getId());
                assertNotNull(rule.getName());
                assertNotNull(rule.getType());
            }
        } finally {
            engine.stop();
        }
    }

    @Test
    void stopIsIdempotent(@TempDir Path tmp) {
        AlertRuleEngine engine = AlertRuleEngine.get();
        engine.start(tmp, null);
        engine.stop();
        engine.stop(); // should not throw
        engine.stop();
    }

    @Test
    void restartReplacesScheduler(@TempDir Path tmp) {
        AlertRuleEngine engine = AlertRuleEngine.get();
        engine.start(tmp, null);
        engine.start(tmp, null); // should not throw — restarts cleanly
        engine.stop();
    }
}
