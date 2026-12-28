package com.crm.importapi.messaging;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
class SqsMessagePublisherTest {

    @Test
    void shouldPublishMessageToConfiguredQueueUrl() {
        SqsClient sqsClient = mock(SqsClient.class);
        when(sqsClient.sendMessage(org.mockito.ArgumentMatchers.any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("msg-123").build());

        SqsMessagePublisher publisher = new SqsMessagePublisher(sqsClient, "https://sqs.us-east-1.amazonaws.com/123/q");
        publisher.publish("{\"jobId\":42}");

        verify(sqsClient).sendMessage(argThat((SendMessageRequest req) ->
                "https://sqs.us-east-1.amazonaws.com/123/q".equals(req.queueUrl())
                        && "{\"jobId\":42}".equals(req.messageBody())
        ));
    }
}