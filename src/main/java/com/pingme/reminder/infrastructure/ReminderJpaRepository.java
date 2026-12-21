package com.pingme.reminder.infrastructure;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stage 9 — Spring Data repository for {@link ReminderEntity}. Infrastructure, not a port.
 *
 * <p>This is what the domain's {@code ReminderRepository} used to be. It still earns its keep —
 * derived queries and generated CRUD are a real convenience — it just no longer sits where
 * business rules can see it. Package-private, so only {@link ReminderRepositoryAdapter} can use it.
 *
 * <p>{@code findByUserId} is a derived query: Spring Data parses the method name at startup and
 * writes {@code SELECT ... FROM reminders WHERE user_id = ?}. Note the name is simpler than the old
 * {@code findByUser_Id} — that underscore was there to navigate the {@code @ManyToOne} association
 * into the user's id. With a plain {@code userId} column there is nothing to navigate.
 */
interface ReminderJpaRepository extends JpaRepository<ReminderEntity, Long> {

	List<ReminderEntity> findByUserId(Long userId);

}
