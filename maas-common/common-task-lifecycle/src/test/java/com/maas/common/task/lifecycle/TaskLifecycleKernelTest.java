package com.maas.common.task.lifecycle;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 内核：转换校验 / 规范 / 策略。 */
class TaskLifecycleKernelTest {

    enum St implements TaskStatus {
        PENDING("pending", false, false),
        RUNNING("running", false, false),
        PAUSED("paused", false, false),
        SUCCEEDED("succeeded", true, false),
        FAILED("failed", false, true),
        CANCELLED("cancelled", true, false),
        ABANDONED("abandoned", true, false);

        private final String wire;
        private final boolean terminal;
        private final boolean retriable;

        St(String wire, boolean terminal, boolean retriable) {
            this.wire = wire;
            this.terminal = terminal;
            this.retriable = retriable;
        }

        @Override
        public String wire() {
            return wire;
        }

        @Override
        public boolean terminal() {
            return terminal;
        }

        @Override
        public boolean retriable() {
            return retriable;
        }
    }

    enum Ev { SUBMIT, ACCEPT, PROGRESS, COMPLETE, FAIL, CANCEL, RETRY, RETRY_EXHAUSTED, PAUSE, RESUME }

    static class Machine extends BaseTaskStateMachine<St, Ev> {
        @Override
        protected Collection<St> states() {
            return List.of(St.values());
        }

        @Override
        protected List<Transition<St, Ev>> transitions() {
            return List.of(
                    new Transition<>(St.PENDING, Ev.SUBMIT, St.PENDING),
                    new Transition<>(St.PENDING, Ev.ACCEPT, St.RUNNING),
                    new Transition<>(St.RUNNING, Ev.PROGRESS, St.RUNNING),
                    new Transition<>(St.RUNNING, Ev.PAUSE, St.PAUSED),
                    new Transition<>(St.PAUSED, Ev.RESUME, St.RUNNING),
                    new Transition<>(St.RUNNING, Ev.COMPLETE, St.SUCCEEDED),
                    new Transition<>(St.RUNNING, Ev.FAIL, St.FAILED),
                    new Transition<>(St.FAILED, Ev.RETRY, St.PENDING),
                    new Transition<>(St.FAILED, Ev.RETRY_EXHAUSTED, St.ABANDONED),
                    new Transition<>(St.PENDING, Ev.CANCEL, St.CANCELLED),
                    new Transition<>(St.RUNNING, Ev.CANCEL, St.CANCELLED));
        }
    }

    private final Machine machine = new Machine();

    @Test
    void transitionAndTerminal() {
        machine.validate();
        assertEquals(St.RUNNING, machine.transition(St.PENDING, Ev.ACCEPT));
        assertEquals(St.PAUSED, machine.transition(St.RUNNING, Ev.PAUSE));
        assertEquals(St.RUNNING, machine.transition(St.PAUSED, Ev.RESUME));
        assertTrue(machine.isTerminal(St.SUCCEEDED));
        assertTrue(machine.isTerminal(St.ABANDONED));
        assertFalse(machine.isTerminal(St.FAILED));
        assertTrue(machine.isRetriable(St.FAILED));
        assertThrows(IllegalTransitionException.class, () -> machine.transition(St.SUCCEEDED, Ev.RETRY));
        assertThrows(IllegalTransitionException.class, () -> machine.transition(St.PENDING, Ev.COMPLETE));
    }

    @Test
    void normsRejectFailedAsTerminal() {
        TaskLifecycleNorms.assertConforms(List.of(St.values()));
        TaskStatus bad = new TaskStatus() {
            @Override
            public String wire() {
                return TaskLifecycleNorms.FAILED;
            }

            @Override
            public boolean terminal() {
                return true;
            }

            @Override
            public boolean retriable() {
                return true;
            }
        };
        assertThrows(IllegalStateException.class, () -> TaskLifecycleNorms.assertConforms(List.of(bad)));
    }

    @Test
    void retryWatchdogRetention() {
        RetryPolicy retry = new RetryPolicy(3, 1000, 10000, 0.0);
        assertEquals(1000, retry.nextDelayMs(1, 0.5));
        assertEquals(2000, retry.nextDelayMs(2, 0.5));
        assertEquals(10000, retry.nextDelayMs(5, 0.5)); // 触发上限
        assertFalse(retry.exhausted(2));
        assertTrue(retry.exhausted(3));
        RetryPolicy jittered = new RetryPolicy(3, 1000, 10000, 0.5);
        assertTrue(jittered.nextDelayMs(1, 1.0) >= jittered.nextDelayMs(1, 0.0));

        WatchdogPolicy wd = new WatchdogPolicy(1000);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        assertTrue(wd.timedOut(wd.deadline(now), now.plusMillis(1001)));
        assertFalse(wd.timedOut(wd.deadline(now), now.plusMillis(500)));
        assertFalse(new WatchdogPolicy(0).timedOut(new WatchdogPolicy(0).deadline(now), now.plusSeconds(9999)));

        RetentionPolicy rp = new RetentionPolicy(7, 20);
        assertTrue(rp.expired(now.minusMillis(Duration8days()), now));
        assertFalse(rp.expired(now.minusMillis(1000), now));
        assertEquals(20, rp.keepCount());
    }

    private long Duration8days() {
        return 8L * 24 * 3600 * 1000;
    }
}
