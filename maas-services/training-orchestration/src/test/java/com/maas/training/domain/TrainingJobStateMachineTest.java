/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.statemachine.TrainingJobStateMachine;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 训练任务状态机：合法/非法转换、幂等与终态（ADR-0009 P1）。 */
class TrainingJobStateMachineTest {

    @Test
    void allowedEdges() {
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PENDING, JobStatus.QUEUED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PENDING, JobStatus.RUNNING));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.QUEUED, JobStatus.RUNNING));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.QUEUED, JobStatus.FAILED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.PAUSED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.SUCCEEDED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.FAILED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PAUSED, JobStatus.QUEUED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.FAILED, JobStatus.CANCELLED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PENDING, JobStatus.CANCELLED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PENDING, JobStatus.SUCCEEDED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.PAUSED, JobStatus.SUCCEEDED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.FAILED, JobStatus.QUEUED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.FAILED, JobStatus.ABANDONED));
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.ABANDONED, JobStatus.QUEUED));
    }

    @Test
    void illegalEdges() {
        assertFalse(TrainingJobStateMachine.canTransition(JobStatus.SUCCEEDED, JobStatus.RUNNING));
        assertFalse(TrainingJobStateMachine.canTransition(JobStatus.CANCELLED, JobStatus.RUNNING));
        assertFalse(TrainingJobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.QUEUED));
        assertFalse(TrainingJobStateMachine.canTransition(JobStatus.ABANDONED, JobStatus.RUNNING));
        assertFalse(TrainingJobStateMachine.canTransition(JobStatus.ABANDONED, JobStatus.FAILED));
        assertFalse(TrainingJobStateMachine.canTransition(null, JobStatus.RUNNING));
        assertThrows(IllegalStateException.class,
                () -> TrainingJobStateMachine.assertTransition(JobStatus.SUCCEEDED, JobStatus.RUNNING));
    }

    @Test
    void sameStateIsIdempotent() {
        assertTrue(TrainingJobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.RUNNING));
        assertDoesNotThrow(() -> TrainingJobStateMachine.assertTransition(JobStatus.FAILED, JobStatus.FAILED));
    }

    @Test
    void terminalStates() {
        assertTrue(TrainingJobStateMachine.isTerminal(JobStatus.SUCCEEDED));
        assertTrue(TrainingJobStateMachine.isTerminal(JobStatus.CANCELLED));
        assertTrue(TrainingJobStateMachine.isTerminal(JobStatus.ABANDONED));
        assertFalse(TrainingJobStateMachine.isTerminal(JobStatus.FAILED));
        assertFalse(TrainingJobStateMachine.isTerminal(JobStatus.RUNNING));
    }

    @Test
    void entityTransitionsAreIdempotent() {
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.PENDING);
        job.markQueued();
        job.markQueued();
        assertEquals(JobStatus.QUEUED, job.getStatus());
        job.markRunning();
        job.markRunning();
        assertEquals(JobStatus.RUNNING, job.getStatus());
        job.markFailed("boom");
        job.markFailed("boom2");
        assertEquals(JobStatus.FAILED, job.getStatus());
        assertEquals("boom2", job.getErrorMessage());
        job.cancel();
        job.cancel();
        assertEquals(JobStatus.CANCELLED, job.getStatus());
    }

    @Test
    void retryAbandonReviveLifecycle() {
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        job.setRetryCount(0);
        job.setMaxRetries(3);
        job.markFailed("boom");
        job.beginRetry();
        assertEquals(JobStatus.QUEUED, job.getStatus());
        assertEquals(1, job.getRetryCount());
        assertEquals(null, job.getErrorMessage());
        job.setStatus(JobStatus.FAILED);
        job.setRetryCount(3);
        assertFalse(job.canRetry());
        job.markAbandoned("retry limit exhausted");
        assertEquals(JobStatus.ABANDONED, job.getStatus());
        job.revive();
        assertEquals(JobStatus.QUEUED, job.getStatus());
        assertEquals(0, job.getRetryCount());
    }

    @Test
    void pausedResumeKeepsRetryCount() {
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        job.setRetryCount(2);
        job.markPaused();
        job.resume();
        assertEquals(JobStatus.QUEUED, job.getStatus());
        assertEquals(2, job.getRetryCount());
    }

    @Test
    void illegalEntityTransitionThrows() {
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        assertThrows(IllegalStateException.class, job::markQueued);
        TrainingJob paused = new TrainingJob();
        paused.setStatus(JobStatus.PAUSED);
        assertDoesNotThrow(() -> paused.markSucceeded(null));   // 实际已完成 → 转 succeeded
        assertEquals(JobStatus.SUCCEEDED, paused.getStatus());
    }
}
