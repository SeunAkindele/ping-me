package com.pingme.reminder.infrastructure;

import com.pingme.reminder.application.ReminderClaimService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Stage 5/9 — Inbound adapter: the only reminder trigger in the process.
 *
 * <p>A background job here is a method Spring calls on a scheduler thread, outside any HTTP
 * request. One component scans the {@code reminders} table. Users are data on a row, not owners of
 * their own timer.
 *
 * <h3>Why not one cron job per user</h3>
 *
 * <p>It is the obvious first design and it collapses quickly. A timer per user means thousands of
 * timers competing for threads; a failed timer fails silently, for one user, and nobody finds out;
 * every process restart loses all of them and needs a due-query to rebuild — which is the query
 * this design uses anyway, so the timers bought nothing. Storing reminders as rows and scanning
 * them means one code path, one place to add a metric, and a restart that costs one tick.
 *
 * <h3>Stage 9 placement</h3>
 *
 * <p>This class is in {@code infrastructure} for the same reason a controller is in {@code api}:
 * something outside the application decides when it runs. {@code @Scheduled} is the trigger,
 * {@code @ConditionalOnProperty} is deployment wiring, and {@code Instant.now()} is a read of the
 * system clock. All three are integration concerns, and all three are exactly what you want to keep
 * out of a use case — which is why {@link ReminderClaimService} takes {@code now} as a parameter
 * and {@code ReminderClaimServiceTest} can drive it with a fixed timestamp.
 *
 * <h3>Concurrency</h3>
 *
 * <p>{@code fixedDelay} starts the next tick {@code pingme.scheduler.interval} after this one
 * <em>returns</em>, so this JVM never runs two claims at once. That says nothing about a second
 * instance of the application — and in production there will be one, during every rolling deploy.
 * The row lock in {@code ReminderRepositoryAdapter} is what covers that case. Two mechanisms,
 * because they solve two different problems.
 *
 * <h3>Why the scheduled method stays this thin</h3>
 *
 * <p>Note there is no {@code @Transactional} here, and putting one on this class would not work the
 * way you would hope: Spring's scheduler enters through the proxy, but the proxy cannot intercept
 * the call this method makes to itself. The transaction lives on {@link ReminderClaimService},
 * reached through its own proxy. This is the classic self-invocation trap, and keeping the trigger
 * thin is how you stay clear of it.
 *
 * <p>If the claim throws, that transaction rolls back, Spring logs the exception, and the next tick
 * tries again. Nothing is marked sent here — this component only decides what is due.
 */
@Component
@ConditionalOnProperty(prefix = "pingme.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReminderScheduler {

	private static final Logger log = LoggerFactory.getLogger(ReminderScheduler.class);

	private final ReminderClaimService reminderClaimService;
	private final SchedulerProperties properties;

	public ReminderScheduler(ReminderClaimService reminderClaimService, SchedulerProperties properties) {
		this.reminderClaimService = reminderClaimService;
		this.properties = properties;
		log.info(
				"Reminder scheduler enabled: one claim loop every {} after the previous tick, batch size {}",
				properties.interval(),
				properties.batchSize());
	}

	@Scheduled(fixedDelayString = "${pingme.scheduler.interval}")
	public void claimDueReminders() {
		reminderClaimService.claimDueReminders(Instant.now(), properties.batchSize());
	}

}
