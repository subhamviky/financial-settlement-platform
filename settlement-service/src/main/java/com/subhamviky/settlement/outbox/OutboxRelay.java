package com.subhamviky.settlement.outbox;

import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox sweeper: publishes unpublished events in order and marks them
 * published. At-least-once: a crash between publish and commit re-publishes,
 * so consumers de-duplicate on event_id.
 */
@Component
public class OutboxRelay {

    private final OutboxRepository outbox;
    private final EventPublisher publisher;

    public OutboxRelay(OutboxRepository outbox, EventPublisher publisher) {
        this.outbox = outbox;
        this.publisher = publisher;
    }

    // The first run is at start-up by default (initial delay 0); a test that must see events still in the outbox sets
    // settlement.outbox.relay-initial-delay-ms so that no timer run can publish them first.
    @Scheduled(fixedDelayString = "${settlement.outbox.relay-interval-ms:2000}",
               initialDelayString = "${settlement.outbox.relay-initial-delay-ms:0}")
    @Transactional
    public int relay() {
        List<OutboxEvent> batch = outbox.findByPublishedAtIsNullOrderByIdAsc(PageRequest.of(0, 100));
        for (OutboxEvent event : batch) {
            publisher.publish(event);
            event.markPublished();
        }
        return batch.size();
    }
}
