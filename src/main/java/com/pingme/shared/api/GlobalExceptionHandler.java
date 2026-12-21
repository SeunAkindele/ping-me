package com.pingme.shared.api;

import com.pingme.shared.domain.DuplicateResourceException;
import com.pingme.shared.domain.ResourceNotFoundException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Stage 4/9 — The single place where a failure becomes an HTTP status code.
 *
 * <p>This class is the translator that lets the inner layers stay framework-free. A service throws
 * {@link ResourceNotFoundException} — a statement about the domain. Only here does that become
 * {@code 404}. Because the mapping lives in one class, every controller returns consistent errors
 * without a single {@code try/catch}, and adding a new domain exception is one method, not a sweep
 * through the controllers.
 *
 * <p>It belongs in {@code api} because status codes are an HTTP concern. A different inbound
 * adapter would translate the same exceptions differently, and neither translation belongs to the
 * domain that raised them.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<ErrorResponse> handleNotFound(ResourceNotFoundException ex) {
		return error(HttpStatus.NOT_FOUND, ex.getMessage());
	}

	@ExceptionHandler(DuplicateResourceException.class)
	public ResponseEntity<ErrorResponse> handleDuplicate(DuplicateResourceException ex) {
		return error(HttpStatus.CONFLICT, ex.getMessage());
	}

	/**
	 * Domain invariants are enforced with {@code IllegalArgumentException} (see
	 * {@code User.requireEmail} or {@code Reminder.requireTitle}). A violated invariant means the
	 * caller sent something the business does not accept, so it is a 400, not a 500.
	 */
	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ErrorResponse> handleBadRequest(IllegalArgumentException ex) {
		return error(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	/** Bean Validation failures from {@code @Valid} on a request DTO. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
		String message = ex.getBindingResult().getFieldErrors().stream()
				.findFirst()
				.map(error -> error.getField() + ": " + error.getDefaultMessage())
				.orElse("Validation failed");
		return error(HttpStatus.BAD_REQUEST, message);
	}

	private static ResponseEntity<ErrorResponse> error(HttpStatus status, String message) {
		ErrorResponse body = new ErrorResponse(Instant.now(), status.value(), status.getReasonPhrase(), message);
		return ResponseEntity.status(status).body(body);
	}

}
