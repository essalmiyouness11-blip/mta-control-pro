package com.agency.mtacontrol.security.alerts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AlertRuleStoreTest {

    @Test
    void existsFalseInitially(@TempDir Path tmp) {
        AlertRuleStore store = new AlertRuleStore(tmp);
        assertFalse(store.exists());
    }

    @Test
    void loadReturnsEmptyWhenNoFile(@TempDir Path tmp) {
        AlertRuleStore store = new AlertRuleStore(tmp);
        assertTrue(store.load().isEmpty());
    }

    @Test
    void saveAndLoadRoundTrips(@TempDir Path tmp) {
        AlertRuleStore store = new AlertRuleStore(tmp);
        AlertRule rule = new AlertRule("r1", "Test rule", AlertRule.Type.FAILED_LOGIN_SPIKE);
        rule.setThreshold(10);
        rule.setWindowMinutes(5);
        rule.setEnabled(false);

        assertTrue(store.save(List.of(rule)));
        assertTrue(store.exists());

        List<AlertRule> loaded = store.load();
        assertEquals(1, loaded.size());
        AlertRule r = loaded.get(0);
        assertEquals("r1", r.getId());
        assertEquals("Test rule", r.getName());
        assertEquals(AlertRule.Type.FAILED_LOGIN_SPIKE, r.getType());
        assertEquals(10, r.getThreshold());
        assertEquals(5, r.getWindowMinutes());
        assertFalse(r.isEnabled());
    }

    @Test
    void saveAtomicReplacesOldContent(@TempDir Path tmp) {
        AlertRuleStore store = new AlertRuleStore(tmp);

        AlertRule v1 = new AlertRule("x", "v1", AlertRule.Type.USER_RATE_ANOMALY);
        v1.setThreshold(100);
        store.save(List.of(v1));

        AlertRule v2 = new AlertRule("x", "v2", AlertRule.Type.USER_RATE_ANOMALY);
        v2.setThreshold(50);
        store.save(List.of(v2));

        List<AlertRule> loaded = store.load();
        assertEquals(1, loaded.size());
        assertEquals("v2", loaded.get(0).getName());
        assertEquals(50, loaded.get(0).getThreshold());
    }

    @Test
    void saveMultipleRules(@TempDir Path tmp) {
        AlertRuleStore store = new AlertRuleStore(tmp);
        List<AlertRule> input = List.of(
                new AlertRule("a", "A", AlertRule.Type.FAILED_LOGIN_SPIKE),
                new AlertRule("b", "B", AlertRule.Type.AFTER_HOURS_DESTRUCTIVE),
                new AlertRule("c", "C", AlertRule.Type.USER_RATE_ANOMALY));
        assertTrue(store.save(input));

        List<AlertRule> loaded = store.load();
        assertEquals(3, loaded.size());
    }

    @Test
    void loadTolerates_malformedJson(@TempDir Path tmp) throws Exception {
        Path alertsDir = tmp.resolve("alerts");
        Files.createDirectories(alertsDir);
        Files.writeString(alertsDir.resolve("rules.json"), "{not valid json}");
        AlertRuleStore store = new AlertRuleStore(tmp);

        // Should return empty, not throw
        assertTrue(store.load().isEmpty());
    }
}
