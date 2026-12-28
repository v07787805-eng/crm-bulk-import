
package com.crm.importapi.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MockMessagePublisherTest {

    private LocalMessageConsumer localMessageConsumer;
    private MockMessagePublisher publisher;

    @BeforeEach
    void setUp() {
        localMessageConsumer = mock(LocalMessageConsumer.class);
        publisher = new MockMessagePublisher(localMessageConsumer);
    }

    @Test
    void publishShouldDelegateMessageToLocalConsumer() {
        String message = "{\"jobId\":123}";

        assertDoesNotThrow(() -> publisher.publish(message));

        verify(localMessageConsumer).consume(message);
    }

    @Test
    void publishShouldPropagateConsumerException() {
        String message = "{\"jobId\":123}";

        doThrow(new IllegalStateException("Consumer failed"))
                .when(localMessageConsumer).consume(message);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> publisher.publish(message)
        );

        assertEquals("Consumer failed", exception.getMessage());
        verify(localMessageConsumer).consume(message);
    }

    @Test
    void publishShouldPassEmptyMessageToConsumer() {
        publisher.publish("");

        verify(localMessageConsumer).consume("");
    }
}
