/**
 * Cross-cutting concerns that genuinely belong to no single business module.
 *
 * <p>Stage 9 — This package is the one that needs discipline. "Shared" is where code lands when
 * nobody wants to decide which module owns it, and a shared package that keeps growing is how a
 * modular monolith decays back into a ball of mud: every module depends on {@code shared}, so
 * anything put here is, in effect, global. The bar for adding a class is therefore high — it must
 * be used by several modules <em>and</em> be owned by none of them.
 *
 * <p>What qualifies today:
 *
 * <ul>
 *   <li>{@code shared.domain} — the two exceptions that describe outcomes every module can
 *       produce ("not found", "already exists"). Framework-free, like any domain code.</li>
 *   <li>{@code shared.api} — the HTTP edge that is not tied to a resource: the global exception
 *       handler that maps those exceptions to status codes, plus the health and hello probes from
 *       Stage 1.</li>
 *   <li>{@code shared.application} / {@code shared.infrastructure} — the Stage 1 greeting port and
 *       its adapter, and the thread pool used by asynchronous event listeners.</li>
 * </ul>
 *
 * <p>Note which way the dependency runs: {@code shared} knows nothing about {@code user},
 * {@code reminder}, {@code notification} or {@code audit}. If a class in here ever needs to import
 * one of them, it is not shared — it belongs to that module.
 */
package com.pingme.shared;
