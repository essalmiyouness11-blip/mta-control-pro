package com.agency.mtacontrol.service.operation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the three Managed Operation Framework additions:
 * OperationRegistry, TargetStateMachine, and OperationEvent.
 */
class OperationFrameworkTest {

    // ==================== OperationRegistry ====================

    @Nested
    class RegistryTest {

        @BeforeEach
        void setUp() {
            OperationRegistry.instance().clear();
        }

        @Test
        void register_and_create() {
            OperationRegistry.instance().register("test-op", "aws", () -> new StubOperation("test"));
            assertTrue(OperationRegistry.instance().has("test-op"));
            Operation<String, String> op = OperationRegistry.instance().create("test-op");
            assertNotNull(op);
            assertEquals("test", op.getMetadata().getTitle());
        }

        @Test
        void create_unknown_returns_null() {
            assertNull(OperationRegistry.instance().create("nonexistent"));
        }

        @Test
        void listByCategory() {
            OperationRegistry.instance().register("a1", "aws", () -> new StubOperation("A1"));
            OperationRegistry.instance().register("a2", "aws", () -> new StubOperation("A2"));
            OperationRegistry.instance().register("d1", "dns", () -> new StubOperation("D1"));

            assertEquals(3, OperationRegistry.instance().size());
            assertEquals(2, OperationRegistry.instance().listByCategory("aws").size());
            assertEquals(1, OperationRegistry.instance().listByCategory("dns").size());
            assertEquals(0, OperationRegistry.instance().listByCategory("unknown").size());
        }

        @Test
        void listAll() {
            OperationRegistry.instance().register("x", "cat", () -> new StubOperation("X"));
            OperationRegistry.instance().register("y", "cat", () -> new StubOperation("Y"));
            assertEquals(List.of("x", "y"), OperationRegistry.instance().listAll());
        }

        @Test
        void create_returns_fresh_instances() {
            OperationRegistry.instance().register("fresh", "t", () -> new StubOperation("F"));
            Operation<?, ?> a = OperationRegistry.instance().create("fresh");
            Operation<?, ?> b = OperationRegistry.instance().create("fresh");
            assertNotSame(a, b);
        }
    }

    // ==================== TargetStateMachine + OperationEvent ====================

    @Nested
    class TargetStateMachineTest {

        private Target target;
        private List<OperationEvent> collectedEvents;

        @BeforeEach
        void setUp() {
            target = Target.of("t1", "Test Target");
            collectedEvents = new ArrayList<>();
            target.setEventSink(collectedEvents::add);
        }

        @Test
        void initial_state_is_QUEUED() {
            assertEquals(Target.State.QUEUED, target.getState());
        }

        @Test
        void normal_forward_flow_emits_events() {
            target.markRunning("starting");
            target.markSuccess("done");

            assertEquals(Target.State.SUCCESS, target.getState());
            assertEquals(2, collectedEvents.size());

            OperationEvent e1 = collectedEvents.get(0);
            assertEquals("t1", e1.targetId());
            assertEquals(Target.State.QUEUED, e1.oldState());
            assertEquals(Target.State.RUNNING, e1.newState());
            assertEquals("starting", e1.message());

            OperationEvent e2 = collectedEvents.get(1);
            assertEquals(Target.State.RUNNING, e2.oldState());
            assertEquals(Target.State.SUCCESS, e2.newState());
        }

        @Test
        void failed_transition_emits_event() {
            target.markRunning();
            target.markFailed("timeout");

            assertEquals(Target.State.FAILED, target.getState());
            assertEquals(2, collectedEvents.size());
            assertEquals(Target.State.FAILED, collectedEvents.get(1).newState());
            assertEquals("timeout", collectedEvents.get(1).message());
        }

        @Test
        void skipped_from_queued_emits_event() {
            target.markSkipped("no public IP");

            assertEquals(Target.State.SKIPPED, target.getState());
            assertEquals(1, collectedEvents.size());
            assertEquals(Target.State.QUEUED, collectedEvents.get(0).oldState());
            assertEquals(Target.State.SKIPPED, collectedEvents.get(0).newState());
        }

        @Test
        void retry_flow_emits_events() {
            target.markRunning();
            target.markFailed("error");
            target.markRetrying();
            target.markRunning("retry attempt");
            target.markSuccess("ok");

            assertEquals(5, collectedEvents.size());
            assertEquals(Target.State.FAILED, collectedEvents.get(1).newState());
            assertEquals(Target.State.RETRYING, collectedEvents.get(2).newState());
            assertEquals(Target.State.RUNNING, collectedEvents.get(3).newState());
            assertEquals(Target.State.SUCCESS, collectedEvents.get(4).newState());
        }

        @Test
        void same_state_transition_is_noop() {
            target.markRunning();
            target.markRunning("still running");

            // Only 1 event — the second markRunning is a no-op
            assertEquals(1, collectedEvents.size());
        }

        @Test
        void direct_queued_to_success_allowed() {
            // Some operations skip RUNNING when the workflow callback
            // doesn't emit per-target messages
            target.markSuccess("done directly");
            assertEquals(Target.State.SUCCESS, target.getState());
            assertEquals(1, collectedEvents.size());
        }

        @Test
        void event_has_timestamp() {
            target.markRunning();
            assertNotNull(collectedEvents.get(0).time());
        }

        @Test
        void no_event_sink_does_not_throw() {
            Target t2 = Target.of("t2", "No Sink");
            // No setEventSink — transitions should work fine
            assertDoesNotThrow(() -> {
                t2.markRunning();
                t2.markSuccess("ok");
            });
        }

        @Test
        void markFailed_with_throwable_emits_event() {
            target.markRunning();
            target.markFailed(new RuntimeException("boom"));

            assertEquals(2, collectedEvents.size());
            assertTrue(collectedEvents.get(1).message().contains("boom"));
            assertEquals(Target.State.FAILED, target.getState());
            assertNotNull(target.getError());
        }
    }

    // ==================== OperationEvent record ====================

    @Nested
    class OperationEventTest {

        @Test
        void factory_method() {
            OperationEvent e = OperationEvent.of("t1", Target.State.QUEUED, Target.State.RUNNING, "go");
            assertEquals("t1", e.targetId());
            assertEquals(Target.State.QUEUED, e.oldState());
            assertEquals(Target.State.RUNNING, e.newState());
            assertEquals("go", e.message());
            assertNotNull(e.time());
        }

        @Test
        void record_equality() {
            // Two events with same data at different times are NOT equal (different Instant)
            OperationEvent a = OperationEvent.of("t1", Target.State.QUEUED, Target.State.RUNNING, "x");
            OperationEvent b = OperationEvent.of("t1", Target.State.QUEUED, Target.State.RUNNING, "x");
            // time differs → not equal
            assertNotEquals(a, b);
        }
    }

    // ==================== Stub Operation for Registry Tests ====================

    private static class StubOperation implements Operation<String, String> {
        private final String title;

        StubOperation(String title) { this.title = title; }

        @Override
        public OperationMetadata getMetadata() {
            return OperationMetadata.builder().title(title).category("test").build();
        }

        @Override
        public Plan plan(String input, com.agency.mtacontrol.service.job.JobContext ctx) {
            return Plan.ofSummary("stub");
        }

        @Override
        public String execute(String input, com.agency.mtacontrol.service.job.JobContext ctx) {
            return "done";
        }
    }
}
