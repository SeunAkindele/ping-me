package com.pingme.reminder.api;

import com.pingme.reminder.application.CreateReminderCommand;
import com.pingme.reminder.application.ReminderService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stage 4/9 — HTTP adapter for reminder resources.
 *
 * <ul>
 *   <li>{@code POST /reminders} — create a reminder for an existing user (201)</li>
 *   <li>{@code GET /reminders} — list reminders; optional {@code ?userId=} filter</li>
 *   <li>{@code GET /reminders/{id}} — fetch one reminder (404 if absent)</li>
 *   <li>{@code DELETE /reminders/{id}} — remove a reminder and its jobs (204)</li>
 * </ul>
 *
 * <p>Every method is the same four moves: unpack the HTTP input, call one use case, project the
 * result onto a response record, pick a status code. There is no branching and no error handling,
 * because branching on business conditions belongs in the application layer and errors belong to
 * {@code GlobalExceptionHandler}. A controller that stays this boring is a controller that is
 * doing its job.
 *
 * <h3>Why controllers must not know database details</h3>
 *
 * <p>Stage 9 answers this structurally: {@code reminder.api} depends on
 * {@code reminder.application} and {@code reminder.domain}, and cannot see
 * {@code reminder.infrastructure}. So "just inject the repository here, it is only a read" is not
 * available. The reasons it should not be:
 *
 * <ul>
 *   <li><b>Transactions.</b> A repository call from a controller runs in its own implicit
 *       transaction. Two of them are two units of work, and a half-applied change is the result.</li>
 *   <li><b>Reuse.</b> Logic in a controller is reachable only over HTTP. The scheduler, the worker
 *       and the tests all need the same use cases, and none of them speaks HTTP.</li>
 *   <li><b>Erosion.</b> The first direct repository call is always harmless. It is the twentieth —
 *       with a status check and a loop around it — that makes the controller the real service layer
 *       and leaves the actual service layer as decoration.</li>
 * </ul>
 */
@RestController
@RequestMapping("/reminders")
public class ReminderController {

	private final ReminderService reminderService;

	public ReminderController(ReminderService reminderService) {
		this.reminderService = reminderService;
	}

	/**
	 * Translates the HTTP request into the use case's own input type. That one line of mapping is
	 * what keeps {@link ReminderService} callable from anywhere — see {@link CreateReminderCommand}.
	 */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ReminderResponse createReminder(@Valid @RequestBody CreateReminderRequest request) {
		CreateReminderCommand command = new CreateReminderCommand(
				request.userId(), request.title(), request.description(), request.scheduledTime());
		return ReminderResponse.from(reminderService.createReminder(command));
	}

	@GetMapping
	public List<ReminderResponse> listReminders(@RequestParam(required = false) Long userId) {
		return reminderService.listReminders(userId).stream().map(ReminderResponse::from).toList();
	}

	@GetMapping("/{id}")
	public ReminderResponse getReminder(@PathVariable Long id) {
		return ReminderResponse.from(reminderService.getReminder(id));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteReminder(@PathVariable Long id) {
		reminderService.deleteReminder(id);
	}

}
