package com.pingme.reminder.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderJobRepository;
import com.pingme.reminder.domain.ReminderRepository;
import com.pingme.reminder.domain.ReminderStatus;
import com.pingme.user.domain.User;
import com.pingme.user.domain.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Stage 5 — Claim rules against real PostgreSQL. An in-memory fake would not take
 * {@code FOR UPDATE SKIP LOCKED}, so it cannot prove the duplicate-processing guard. This is the
 * dividing line for choosing a test's fidelity: the rule being verified <em>is</em> a database
 * behaviour, so the database has to be real.
 *
 * <p>Stage 9 — Every field injected below is a domain <b>port</b>
 * ({@code ReminderRepository}, {@code ReminderJobRepository}, {@code UserRepository}), not a
 * {@code JpaRepository}. The test therefore reads as a statement about the application's own
 * vocabulary, and would still compile if the adapters behind those ports were rewritten for a
 * different store.
 */
@SpringBootTest(properties = {"pingme.scheduler.enabled=false", "pingme.worker.enabled=false"})
@Testcontainers
class ReminderClaimServiceTest {

	private static final Instant CLAIM_TIME = Instant.parse("2030-01-01T00:00:00Z");
	private static final Instant DUE = Instant.parse("2029-12-31T23:00:00Z");
	private static final Instant FUTURE = Instant.parse("2031-01-01T00:00:00Z");

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private ReminderClaimService reminderClaimService;

	@Autowired
	private ReminderRepository reminderRepository;

	@Autowired
	private ReminderJobRepository reminderJobRepository;

	@Autowired
	private UserRepository userRepository;

	@BeforeEach
	void clean() {
		// Jobs reference reminders (FK), so they must be deleted first.
		reminderJobRepository.deleteAll();
		reminderRepository.deleteAll();
		userRepository.deleteAll();
	}

	@Test
	void claimsDuePendingRemindersIncludingThoseDueExactlyNow() {
		User user = saveUser();
		Reminder due = saveReminder(user, DUE);
		Reminder dueNow = saveReminder(user, CLAIM_TIME);
		Reminder future = saveReminder(user, FUTURE);

		int claimed = reminderClaimService.claimDueReminders(CLAIM_TIME, 100);

		assertEquals(2, claimed);
		assertEquals(ReminderStatus.PROCESSING, reload(due.getId()).getStatus());
		assertEquals(ReminderStatus.PROCESSING, reload(dueNow.getId()).getStatus());
		assertEquals(ReminderStatus.PENDING, reload(future.getId()).getStatus());
	}

	@Test
	void secondClaimDoesNotTakeRowsAlreadyProcessing() {
		User user = saveUser();
		Reminder due = saveReminder(user, DUE);

		assertEquals(1, reminderClaimService.claimDueReminders(CLAIM_TIME, 100));
		assertEquals(0, reminderClaimService.claimDueReminders(CLAIM_TIME, 100));
		assertEquals(ReminderStatus.PROCESSING, reload(due.getId()).getStatus());
	}

	@Test
	void leavesSentAndFailedRemindersAlone() {
		User user = saveUser();
		Reminder sent = saveReminder(user, DUE);
		sent.markProcessing();
		sent.markSent();
		reminderRepository.save(sent);

		Reminder failed = saveReminder(user, DUE);
		failed.markProcessing();
		failed.markFailed();
		reminderRepository.save(failed);

		assertEquals(0, reminderClaimService.claimDueReminders(CLAIM_TIME, 100));
		assertEquals(ReminderStatus.SENT, reload(sent.getId()).getStatus());
		assertEquals(ReminderStatus.FAILED, reload(failed.getId()).getStatus());
	}

	@Test
	void respectsBatchSizeAndLeavesTheRestPending() {
		User user = saveUser();
		saveReminder(user, DUE);
		saveReminder(user, DUE);
		saveReminder(user, DUE);

		assertEquals(2, reminderClaimService.claimDueReminders(CLAIM_TIME, 2));
		assertEquals(2, countWithStatus(ReminderStatus.PROCESSING));
		assertEquals(1, countWithStatus(ReminderStatus.PENDING));

		assertEquals(1, reminderClaimService.claimDueReminders(CLAIM_TIME, 2));
		assertEquals(3, countWithStatus(ReminderStatus.PROCESSING));
	}

	@Test
	void concurrentClaimsTakeEachDueReminderOnce() throws Exception {
		User user = saveUser();
		int dueCount = 20;
		for (int i = 0; i < dueCount; i++) {
			saveReminder(user, DUE);
		}

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			Callable<Integer> claim = () -> {
				start.await();
				return reminderClaimService.claimDueReminders(CLAIM_TIME, 100);
			};
			Future<Integer> first = pool.submit(claim);
			Future<Integer> second = pool.submit(claim);
			start.countDown();

			assertEquals(dueCount, first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}

		assertEquals(dueCount, countWithStatus(ReminderStatus.PROCESSING));
		assertEquals(0, countWithStatus(ReminderStatus.PENDING));
	}

	@Test
	void rejectsNonPositiveBatchSize() {
		assertThrows(IllegalArgumentException.class, () -> reminderClaimService.claimDueReminders(CLAIM_TIME, 0));
	}

	private User saveUser() {
		return userRepository.save(User.create("Ada Lovelace", "ada@example.com"));
	}

	// Stage 9: a reminder is created with its owner's id, not with the User object.
	private Reminder saveReminder(User user, Instant scheduledTime) {
		return reminderRepository.save(Reminder.create(user.getId(), "Call John", "Discuss project", scheduledTime));
	}

	private Reminder reload(Long id) {
		return reminderRepository.findById(id).orElseThrow();
	}

	private long countWithStatus(ReminderStatus status) {
		List<Reminder> reminders = new ArrayList<>(reminderRepository.findAll());
		return reminders.stream().filter(reminder -> reminder.getStatus() == status).count();
	}

}
