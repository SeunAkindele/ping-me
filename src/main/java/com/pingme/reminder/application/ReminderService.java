package com.pingme.reminder.application;

import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderRepository;
import com.pingme.reminder.domain.event.ReminderCreatedEvent;
import com.pingme.shared.domain.ResourceNotFoundException;
import com.pingme.user.application.UserAccount;
import com.pingme.user.application.UserDirectory;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stage 4/8/9 — Use cases for reminder CRUD.
 *
 * <p>This service handles what a <em>person</em> asks for. The time-driven half of the system lives
 * elsewhere on purpose: {@link ReminderClaimService} claims reminders when they come due, and
 * {@link ReminderJobService} delivers them. Three services rather than one because they have three
 * different callers, three different transaction shapes and three different failure modes — an
 * HTTP request, a 30-second scan, and a slow network send.
 *
 * <h3>Stage 9 — the cross-module dependency</h3>
 *
 * <p>This used to inject {@code UserService} and receive a JPA-mapped {@code User}, which it then
 * stored inside {@code Reminder} as a {@code @ManyToOne} association. It now injects
 * {@link UserDirectory} — the user module's published interface — and receives a flat
 * {@link UserAccount}. The reminder it builds holds a {@code userId}.
 *
 * <p>Three things improved at once:
 *
 * <ul>
 *   <li>This module can no longer read or write another module's table through an ORM
 *       association.</li>
 *   <li>The dependency is on an interface of one method, so the user module is free to change
 *       everything behind it.</li>
 *   <li>The code already looks the way it would if {@code user} became a separate service: an id we
 *       keep, and a call we make.</li>
 * </ul>
 *
 * <p>Note that the lookup is not merely for the email. {@code requireAccount} is also the
 * <b>validation</b>: it throws if the user does not exist, so a reminder can never be created for a
 * phantom owner, and {@code GlobalExceptionHandler} turns that into a clean 404.
 */
@Service
public class ReminderService {

	private final ReminderRepository reminderRepository;
	private final UserDirectory userDirectory;
	private final ApplicationEventPublisher eventPublisher;

	/**
	 * Every dependency is an abstraction: a domain port, a published module contract, and Spring's
	 * own event-publisher interface. There is no concrete class in this constructor, which is why
	 * the whole service can be unit-tested with three small fakes.
	 */
	public ReminderService(
			ReminderRepository reminderRepository,
			UserDirectory userDirectory,
			ApplicationEventPublisher eventPublisher) {
		this.reminderRepository = reminderRepository;
		this.userDirectory = userDirectory;
		this.eventPublisher = eventPublisher;
	}

	/**
	 * Creates a reminder and announces the fact.
	 *
	 * <p>Flow: confirm the owner exists → store a PENDING reminder → publish
	 * {@link ReminderCreatedEvent}. All in one transaction.
	 *
	 * <p><b>Publishing inside the transaction is safe here.</b> The event is handed to the bus
	 * immediately, but every listener in this application is a {@code @TransactionalEventListener}
	 * bound to {@code AFTER_COMMIT}. Spring parks the event until the commit succeeds and discards
	 * it on rollback, so no listener can confirm a reminder that does not exist. {@code
	 * ReminderEventsTest} verifies exactly that, by rolling back on purpose.
	 *
	 * <p>The event is published <em>after</em> {@code save} because the id is assigned by the
	 * database's {@code BIGSERIAL}, and an event without the id would be useless to a subscriber.
	 *
	 * <p>The event also carries the recipient's name and email. That is deliberate
	 * (event-carried state transfer): this method has already looked the user up, so capturing the
	 * values here saves every subscriber from making the same call, and guarantees they all see the
	 * same snapshot.
	 *
	 * @return the stored reminder — the domain object, not an HTTP DTO. Projecting onto the wire is
	 *         the controller's job; see {@link CreateReminderCommand} for why the layers do not
	 *         share types.
	 */
	@Transactional
	public Reminder createReminder(CreateReminderCommand command) {
		UserAccount owner = userDirectory.requireAccount(command.userId());

		Reminder reminder = reminderRepository.save(Reminder.create(
				owner.id(), command.title(), command.description(), command.scheduledTime()));

		eventPublisher.publishEvent(new ReminderCreatedEvent(
				reminder.getId(),
				owner.id(),
				owner.email(),
				owner.name(),
				reminder.getTitle(),
				reminder.getScheduledTime(),
				reminder.getCreatedAt()));

		return reminder;
	}

	/** Lists every reminder, or only one user's when {@code userId} is given. */
	@Transactional(readOnly = true)
	public List<Reminder> listReminders(Long userId) {
		return userId == null
				? reminderRepository.findAll()
				: reminderRepository.findByUserId(userId);
	}

	@Transactional(readOnly = true)
	public Reminder getReminder(Long id) {
		return requireReminder(id);
	}

	/**
	 * Deletes a reminder, and with it (via the database's {@code ON DELETE CASCADE}) every job
	 * queued to deliver it. See {@code V6__cascade_delete_reminder_jobs.sql} for why that cascade
	 * lives in PostgreSQL rather than in JPA.
	 */
	@Transactional
	public void deleteReminder(Long id) {
		reminderRepository.delete(requireReminder(id));
	}

	/**
	 * "Require" rather than "find": these use cases are addressing a reminder the caller believes
	 * exists, so absence is an error to report, not an {@code Optional} to thread through the code.
	 */
	private Reminder requireReminder(Long id) {
		return reminderRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException("Reminder not found: " + id));
	}

}
