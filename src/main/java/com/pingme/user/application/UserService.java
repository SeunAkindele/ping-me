package com.pingme.user.application;

import com.pingme.shared.domain.DuplicateResourceException;
import com.pingme.shared.domain.ResourceNotFoundException;
import com.pingme.user.domain.User;
import com.pingme.user.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stage 4/9 — Use cases for the user module.
 *
 * <p>An application service is a thin coordinator with three responsibilities and no others: open
 * a transaction, call the domain and its ports in the right order, and hand the result back. The
 * rules live in {@link User}; the SQL lives behind {@link UserRepository}. If this class starts
 * accumulating {@code if} statements about the business, they belong in the domain.
 *
 * <p>It implements {@link UserDirectory}, so one class serves two audiences through two doors:
 * {@link #register} is for this module's own controller, while {@link #requireAccount} is the
 * contract neighbours see. A module that injects {@code UserDirectory} cannot call
 * {@code register} even by accident.
 *
 * <h3>Note what this class does NOT mention</h3>
 *
 * <p>There is no {@code CreateUserRequest} and no {@code UserResponse} here. Those are HTTP types
 * that live in {@code user.api}, and the dependency rule runs {@code api → application}, never
 * back. If this service accepted a request DTO, the use case would only be callable over HTTP, and
 * changing a JSON field name would be a change to the application layer.
 *
 * <p>So the use case speaks in its own terms: plain values in, a domain object out. The controller
 * does the translating. Two unambiguous parameters need no wrapper type; where a use case takes
 * four, two of them adjacent strings, it gets one (see
 * {@link com.pingme.reminder.application.CreateReminderCommand}). Judgement, not ceremony.
 *
 * <h3>Why {@code @Transactional} is allowed here but not in the domain</h3>
 *
 * <p>The application layer may know the framework; the domain may not. A transaction is a
 * use-case-level decision — "these steps succeed or fail together" — and the use case is exactly
 * this method. Pushing it down into the domain would make business rules depend on Spring; pushing
 * it up into the controller would tie the unit of work to HTTP and leave every other caller
 * (scheduler, worker, test) without one.
 */
@Service
public class UserService implements UserDirectory {

	private final UserRepository userRepository;

	/**
	 * Stage 9 change: the injected type is the domain port, not a {@code JpaRepository}. This class
	 * compiles with no persistence library present and can be unit-tested against a fake map.
	 */
	public UserService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	/**
	 * Registers a user and returns the stored state.
	 *
	 * <p>The duplicate check and the insert share one transaction, which narrows but does not close
	 * the race: two concurrent registrations can both pass the check before either commits. The
	 * real guarantee is the unique index on {@code users.email} (see
	 * {@code V1__create_users_table.sql}); this check exists to produce a clean 409 instead of a
	 * constraint-violation stack trace. Correctness belongs to the database, the friendly error
	 * belongs here.
	 */
	@Transactional
	public User register(String name, String email) {
		userRepository.findByEmail(email).ifPresent(existing -> {
			throw new DuplicateResourceException("User with email already exists: " + existing.getEmail());
		});

		return userRepository.save(User.create(name, email));
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>{@code readOnly = true} lets Hibernate skip dirty-check bookkeeping and flags the
	 * transaction read-only for the driver, which some deployments route to a read replica.
	 */
	@Override
	@Transactional(readOnly = true)
	public UserAccount requireAccount(Long userId) {
		return userRepository.findById(userId)
				.map(UserAccount::from)
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
	}

}
