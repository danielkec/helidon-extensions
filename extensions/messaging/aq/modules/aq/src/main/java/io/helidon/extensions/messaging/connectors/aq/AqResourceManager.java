/*
 * Copyright (c) 2026 Oracle and/or its affiliates.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.helidon.extensions.messaging.connectors.aq;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import io.helidon.messaging.MessagingException;

/**
 * Serializes replacement of single-use resource generations. Failed operations are never replayed.
 */
final class AqResourceManager implements AutoCloseable {
    private static final System.Logger LOGGER = System.getLogger(AqResourceManager.class.getName());

    private final AqRuntimeConfig config;
    private final AqResourceResolver resolver;
    private final boolean incoming;
    private final ReentrantLock lock;
    private final Condition changed;
    private final Set<Thread> recoveryWorkers = new LinkedHashSet<>();
    private final CompletableFuture<Void> recoveryStopped = new CompletableFuture<>();

    private AqResources current;
    private long publishedAt;
    private AqResources opening;
    private AqResources retiring;
    private Throwable failure;
    private boolean terminal;
    private boolean started;
    private boolean stopped;
    private boolean closed;

    AqResourceManager(AqRuntimeConfig config, AqResourceResolver resolver, boolean incoming) {
        this(config, resolver, incoming, new ReentrantLock());
    }

    AqResourceManager(AqRuntimeConfig config, AqResourceResolver resolver, boolean incoming, ReentrantLock lock) {
        this.config = Objects.requireNonNull(config);
        this.resolver = Objects.requireNonNull(resolver);
        this.incoming = incoming;
        this.lock = lock;
        this.changed = lock.newCondition();
    }

    AqResources open() {
        AqResources resources;
        lock.lock();
        try {
            if (started || stopped || closed) {
                throw new MessagingException("AQ channel cannot be started more than once or after closing");
            }
            started = true;
            resources = new AqResources(config, resolver);
            opening = resources;
        } finally {
            lock.unlock();
        }
        try {
            resources.open(incoming);
            if (!incoming && !publish(resources)) {
                throw new MessagingException("AQ channel closed during startup");
            }
            return resources;
        } catch (Throwable e) {
            // A concurrent drain may already have cancelled the attempt. Only force re-signals the worker.
            resources.closeAsync();
            recordFailure(e, true);
            throw e;
        }
    }

    boolean activate(AqResources initial) throws InterruptedException {
        return initial.activate() && publish(initial);
    }

    AqResources awaitReady() {
        return awaitReady(null, 0);
    }

    AqResources awaitReady(Duration timeout) {
        return awaitReady(timeout, System.nanoTime());
    }

    AqResources awaitReady(Duration timeout, long startedAt) {
        long budget = timeout == null ? 0 : TimeUnit.NANOSECONDS.convert(timeout);
        lock.lock();
        try {
            long remaining = timeout == null ? 0 : budget - (System.nanoTime() - startedAt);
            while (true) {
                if (stopped || closed) {
                    if (timeout == null) {
                        return null;
                    }
                    throw new MessagingException("AQ channel recovery has stopped");
                }
                if (current != null) {
                    // A waiter can reacquire the lock after a late replacement has already been published.
                    if (timeout != null && publishedAt - startedAt > budget) {
                        throw new MessagingException("Timed out waiting for AQ connection recovery");
                    }
                    return current;
                }
                if (!started || terminal) {
                    throw new MessagingException("AQ channel connection is unavailable", failure);
                }
                try {
                    if (timeout == null) {
                        changed.await();
                    } else {
                        if (remaining <= 0) {
                            throw new MessagingException("Timed out waiting for AQ connection recovery", failure);
                        }
                        remaining = changed.awaitNanos(remaining);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new MessagingException("Interrupted waiting for AQ connection recovery", e);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    boolean current(AqResources generation) {
        lock.lock();
        try {
            return !stopped && !closed && current == generation;
        } finally {
            lock.unlock();
        }
    }

    boolean reconnect(AqResources failed, Throwable cause) {
        return canRecover(cause) && startRecovery(failed, cause);
    }

    boolean canRecover(Throwable cause) {
        return config.reconnect().enabled() && AqReconnectSupport.recoverable(cause);
    }

    boolean startRecovery(AqResources failed, Throwable cause) {
        lock.lock();
        try {
            if (stopped || closed || terminal) {
                return false;
            }
            if (current != failed && opening != failed) {
                return started && (current != null || !recoveryWorkers.isEmpty());
            }
            failure = cause;
            current = null;
            opening = null;
            retiring = failed;
            failed.forceClose();
            Thread recovery = Thread.ofVirtual().name("aq-reconnect-" + config.channelName()).unstarted(this::recover);
            recoveryWorkers.add(recovery);
            LOGGER.log(System.Logger.Level.WARNING, "AQ channel {0} lost its provider connection; reconnecting",
                       config.channelName());
            recovery.start();
            changed.signalAll();
            return true;
        } finally {
            lock.unlock();
        }
    }

    void stopRecovery() {
        AqResources pending = stopAttempts();
        if (pending != null) {
            pending.forceClose();
        }
    }

    AqResources stopAttempts() {
        lock.lock();
        try {
            stopped = true;
            recoveryWorkers.forEach(Thread::interrupt);
            changed.signalAll();
            return opening;
        } finally {
            lock.unlock();
        }
    }

    void forceClose() {
        for (AqResources resources : shutdown()) {
            resources.forceClose();
        }
    }

    CompletionStage<Throwable> closeAsync() {
        List<AqResources> closing = shutdown();
        CompletionStage<Throwable> done = recoveryStopped.thenApply(_ -> null);
        for (AqResources resources : closing) {
            done = done.thenCombine(resources.closeAsync(), AqResourceManager::combineFailures);
        }
        return done;
    }

    @Override
    public void close() {
        closeUntil(System.nanoTime() + TimeUnit.NANOSECONDS.convert(config.closeTimeout()));
    }

    void closeUntil(long deadline) {
        List<AqResources> closing = shutdown();
        closing.forEach(AqResources::forceClose);
        MessagingException closeFailure = null;
        for (AqResources resources : closing) {
            try {
                resources.awaitClose(deadline);
            } catch (MessagingException e) {
                if (closeFailure == null) {
                    closeFailure = e;
                } else {
                    closeFailure.addSuppressed(e);
                }
            }
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    private static Throwable combineFailures(Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        if (next != null && first != next) {
            first.addSuppressed(next);
        }
        return first;
    }

    private void recover() {
        try {
            config.reconnect().retry().invoke(this::recoverAttempt);
        } catch (RuntimeException e) {
            lock.lock();
            try {
                if (!stopped && !closed) {
                    failure = e;
                    terminal = true;
                    changed.signalAll();
                    LOGGER.log(System.Logger.Level.ERROR,
                               "AQ channel " + config.channelName() + " connection recovery stopped", e);
                }
            } finally {
                lock.unlock();
            }
        } finally {
            lock.lock();
            try {
                recoveryWorkers.remove(Thread.currentThread());
                if (closed && recoveryWorkers.isEmpty()) {
                    recoveryStopped.complete(null);
                }
            } finally {
                lock.unlock();
            }
        }
    }

    private boolean recoverAttempt() {
        try {
            if (!cleanupRetired()) {
                return false;
            }
        } catch (MessagingException e) {
            recordFailure(e, true);
            return false;
        }
        AqResources resources = nextAttempt();
        if (resources == null) {
            return false;
        }
        try {
            resources.openReplacement(incoming);
            if (publish(resources)) {
                LOGGER.log(System.Logger.Level.INFO, "AQ channel {0} reconnected", config.channelName());
                return true;
            }
            resources.forceClose();
            return false;
        } catch (Throwable e) {
            resources.forceClose();
            boolean recoverable = AqReconnectSupport.recoverable(e);
            lock.lock();
            try {
                retiring = resources;
                opening = null;
                failure = e;
                terminal = !recoverable;
                changed.signalAll();
                if (stopped || closed || terminal) {
                    if (terminal && !stopped && !closed) {
                        LOGGER.log(System.Logger.Level.ERROR,
                                   "AQ channel " + config.channelName()
                                           + " connection recovery stopped after a nonrecoverable failure", e);
                    }
                    return false;
                }
            } finally {
                lock.unlock();
            }
            throw new MessagingException("AQ connection recovery attempt failed", e);
        }
    }

    private boolean cleanupRetired() {
        AqResources resources;
        lock.lock();
        try {
            if (stopped || closed) {
                return false;
            }
            resources = retiring;
        } finally {
            lock.unlock();
        }
        if (resources != null) {
            // Do not accumulate initializer threads if a provider ignores interruption or connection timeouts.
            resources.awaitCleanup();
        }
        lock.lock();
        try {
            if (stopped || closed) {
                return false;
            }
            retiring = null;
            return true;
        } finally {
            lock.unlock();
        }
    }

    private AqResources nextAttempt() {
        lock.lock();
        try {
            if (stopped || closed) {
                return null;
            }
            opening = new AqResources(config, resolver);
            return opening;
        } finally {
            lock.unlock();
        }
    }

    private boolean publish(AqResources resources) {
        lock.lock();
        try {
            if (stopped || closed) {
                return false;
            }
            current = resources;
            publishedAt = System.nanoTime();
            opening = null;
            retiring = null;
            failure = null;
            changed.signalAll();
            return true;
        } finally {
            lock.unlock();
        }
    }

    private void recordFailure(Throwable cause, boolean fatal) {
        lock.lock();
        try {
            failure = cause;
            terminal = fatal;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private List<AqResources> shutdown() {
        lock.lock();
        try {
            closed = true;
            stopped = true;
            recoveryWorkers.forEach(Thread::interrupt);
            if (recoveryWorkers.isEmpty()) {
                recoveryStopped.complete(null);
            }
            changed.signalAll();
            LinkedHashSet<AqResources> resources = new LinkedHashSet<>();
            if (current != null) {
                resources.add(current);
            }
            if (opening != null) {
                resources.add(opening);
            }
            if (retiring != null) {
                resources.add(retiring);
            }
            return List.copyOf(resources);
        } finally {
            lock.unlock();
        }
    }
}
