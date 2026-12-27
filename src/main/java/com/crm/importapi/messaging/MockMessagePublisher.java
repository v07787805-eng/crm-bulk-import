
package com.crm.importapi.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class MockMessagePublisher implements MessagePublisher {

    private static final Logger log =
            LoggerFactory.getLogger(MockMessagePublisher.class);

    private final LocalMessageConsumer localMessageConsumer;

    public MockMessagePublisher(
            LocalMessageConsumer localMessageConsumer
    ) {
        this.localMessageConsumer = localMessageConsumer;
    }

    @Override
    public void publish(String message) {

        log.info("Mock message published: {}", message);

        localMessageConsumer.consume(message);
    }
}
