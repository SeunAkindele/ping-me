package com.pingme.reminder.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stage 9 — Spring Data repository for {@link ReminderJobEntity}. Infrastructure, not a port.
 *
 * <p>Plain CRUD only. The three claim queries need {@code FOR UPDATE SKIP LOCKED}, which Spring
 * Data's derived-query DSL and {@code @Lock} cannot express, so they are hand-written with an
 * {@code EntityManager} in {@link ReminderJobRepositoryAdapter}.
 *
 * <p>The Stage 6 {@code findByIdWithReminderAndUser} {@code JOIN FETCH} query is gone, because the
 * associations it fetched are gone. See {@link ReminderJobRepositoryAdapter} for what replaced it
 * and what that costs.
 */
interface ReminderJobJpaRepository extends JpaRepository<ReminderJobEntity, Long> {

}
