package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.ReminderJob;

/**
 * Stage 9 — Translates between {@link ReminderJob} (domain) and {@link ReminderJobEntity} (row).
 *
 * <p>Same three directions as {@link ReminderMapper}, but {@link #applyChanges} copies six fields
 * instead of one, because an attempt rewrites all of the job's bookkeeping at once: status, the
 * attempt counter, the last error, and three timestamps.
 *
 * <p>Those six fields are exactly why the domain object owns its transitions. A caller that could
 * set them individually could requeue a job without pushing {@code nextAttemptAt} forward, and the
 * worker would retry it on the very next tick, forever. Instead
 * {@code ReminderJob.scheduleRetry(...)} sets them as a group, and this method copies the group.
 * The mapper never decides anything; it only transcribes a decision the domain already made.
 */
final class ReminderJobMapper {

	private ReminderJobMapper() {
	}

	static ReminderJob toDomain(ReminderJobEntity entity) {
		return ReminderJob.restore(
				entity.getId(),
				entity.getReminderId(),
				entity.getStatus(),
				entity.getCreatedAt(),
				entity.getProcessedAt(),
				entity.getAttemptCount(),
				entity.getLastError(),
				entity.getNextAttemptAt(),
				entity.getStartedAt());
	}

	static ReminderJobEntity toNewEntity(ReminderJob job) {
		return new ReminderJobEntity(
				null,
				job.getReminderId(),
				job.getStatus(),
				job.getCreatedAt(),
				job.getProcessedAt(),
				job.getAttemptCount(),
				job.getLastError(),
				job.getNextAttemptAt(),
				job.getStartedAt());
	}

	/** Copies the whole of a job's mutable bookkeeping onto a managed entity. */
	static ReminderJobEntity applyChanges(ReminderJob job, ReminderJobEntity entity) {
		entity.setStatus(job.getStatus());
		entity.setProcessedAt(job.getProcessedAt());
		entity.setAttemptCount(job.getAttemptCount());
		entity.setLastError(job.getLastError());
		entity.setNextAttemptAt(job.getNextAttemptAt());
		entity.setStartedAt(job.getStartedAt());
		return entity;
	}

}
