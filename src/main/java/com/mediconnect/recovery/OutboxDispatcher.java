package com.mediconnect.recovery;

import com.mediconnect.integration.DeliveryException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactional-outbox relay. Three steps per event, never one transaction around an external call:
 * <ol>
 * <li>claim (short TX, {@code FOR UPDATE SKIP LOCKED}): attempt count + 1 and {@code nextAttemptAt = now +
 *     claimTimeout}, so concurrent dispatchers never share an event and a crashed worker's event reappears later;</li>
 * <li>handle (no TX): the handler performs the external work;</li>
 * <li>acknowledge (short TX): PUBLISHED, or a backoff {@code nextAttemptAt}, or FAILED when the error is permanent or
 *     {@code maxDeliveryAttempts} is reached; the handler's {@code onRetriesExhausted} then records the outcome.</li>
 * </ol>
 * Delivery is at-least-once; handlers and providers deduplicate on stable keys. Event types without a handler are
 * informational and acknowledged. The dispatcher is not scheduled here: a future scheduler/controller invokes it.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxEventRepository outbox;
    private final Map<String, OutboxEventHandler> handlers = new HashMap<>();
    private final RecoveryProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    OutboxDispatcher(OutboxEventRepository outbox, List<OutboxEventHandler> handlers, RecoveryProperties properties,
            Clock clock, PlatformTransactionManager transactionManager) {
        this.outbox = outbox;
        handlers.forEach(handler -> this.handlers.put(handler.eventType(), handler));
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private record Claim(List<OutboxMessage> messages, List<OutboxMessage> exhausted) {
    }

    public OutboxDispatchResult dispatchDue(int batchSize) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("batchSize out of range");
        }
        Claim claim = tx.execute(status -> claim(batchSize));
        int published = 0;
        int retried = 0;
        int failed = 0;
        for (OutboxMessage dead : claim.exhausted()) {
            failed++;
            callExhausted(dead, "RETRIES_EXHAUSTED");
        }
        for (OutboxMessage message : claim.messages()) {
            OutboxEventHandler handler = handlers.get(message.eventType());
            try {
                if (handler != null) {
                    handler.handle(message);
                }
                acknowledge(message, OutboxStatus.PUBLISHED, null);
                published++;
            } catch (DeliveryException e) {
                if (settleFailure(message, handler, e.getCode(), e.isRetryable())) {
                    failed++;
                } else {
                    retried++;
                }
            } catch (RuntimeException e) {
                // Unexpected errors are treated as transient; only the exception class is logged, never its message.
                log.warn("Outbox handler error eventId={} type={} cause={}", message.id(), message.eventType(),
                        e.getClass().getSimpleName());
                if (settleFailure(message, handler, "HANDLER_ERROR", true)) {
                    failed++;
                } else {
                    retried++;
                }
            }
        }
        return new OutboxDispatchResult(published, retried, failed);
    }

    private Claim claim(int batchSize) {
        Instant now = clock.instant();
        List<OutboxMessage> messages = new ArrayList<>();
        List<OutboxMessage> exhausted = new ArrayList<>();
        for (OutboxEvent event : outbox.findDuePending(now, Limit.of(batchSize))) {
            int attempt = event.getAttemptCount() + 1;
            event.setAttemptCount(attempt);
            OutboxMessage message = new OutboxMessage(event.getId(), event.getEventType(), event.getAggregateId(),
                    event.getPayload(), event.getIdempotencyKey(), attempt);
            if (attempt > properties.maxDeliveryAttempts()) {
                event.setStatus(OutboxStatus.FAILED);
                exhausted.add(message);
            } else {
                event.setNextAttemptAt(now.plus(properties.claimTimeout()));
                messages.add(message);
            }
            outbox.save(event);
        }
        return new Claim(messages, exhausted);
    }

    /** @return true if the event is now FAILED, false if a retry was scheduled */
    private boolean settleFailure(OutboxMessage message, OutboxEventHandler handler, String code, boolean retryable) {
        boolean giveUp = !retryable || message.attempt() >= properties.maxDeliveryAttempts();
        if (giveUp) {
            acknowledge(message, OutboxStatus.FAILED, null);
            callExhausted(message, code);
            return true;
        }
        acknowledge(message, OutboxStatus.PENDING, clock.instant().plus(backoff(message.attempt())));
        return false;
    }

    private Duration backoff(int attempt) {
        Duration delay = properties.retryBaseDelay().multipliedBy(1L << Math.min(attempt - 1, 20));
        return delay.compareTo(properties.retryMaxDelay()) > 0 ? properties.retryMaxDelay() : delay;
    }

    private void acknowledge(OutboxMessage message, OutboxStatus status, Instant nextAttemptAt) {
        tx.executeWithoutResult(s -> outbox.findById(message.id()).ifPresent(event -> {
            event.setStatus(status);
            if (status == OutboxStatus.PUBLISHED) {
                event.setPublishedAt(clock.instant());
            }
            if (nextAttemptAt != null) {
                event.setNextAttemptAt(nextAttemptAt);
            }
            outbox.save(event);
        }));
    }

    private void callExhausted(OutboxMessage message, String code) {
        OutboxEventHandler handler = handlers.get(message.eventType());
        if (handler == null) {
            return;
        }
        try {
            handler.onRetriesExhausted(message, code);
        } catch (RuntimeException e) {
            log.error("Outbox exhaustion callback failed eventId={} type={} cause={}", message.id(),
                    message.eventType(), e.getClass().getSimpleName());
        }
    }
}
