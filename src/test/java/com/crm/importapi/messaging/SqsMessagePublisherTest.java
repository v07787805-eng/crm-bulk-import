
package com.crm.importapi.messaging;

import com.crm.importapi.service.ImportJobWorkerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SqsMessageConsumerTest {

    private static final String QUEUE_URL =
            "https://sqs.ap-southeast-2.amazonaws.com/123456789012/test-queue";

    private SqsClient sqsClient;
    private ImportJobWorkerService workerService;
    private ObjectMapper objectMapper;
    private SqsMessageConsumer consumer;

    @BeforeEach
    void setUp() {
        sqsClient = mock(SqsClient.class);
        workerService = mock(ImportJobWorkerService.class);
        objectMapper = mock(ObjectMapper.class);

        consumer = new SqsMessageConsumer(
                sqsClient,
                workerService,
                objectMapper,
                QUEUE_URL
        );

        ReflectionTestUtils.setField(consumer, "consumerEnabled", true);
    }

    @Test
    void pollMessagesShouldReturnImmediatelyWhenConsumerDisabled() {
        ReflectionTestUtils.setField(consumer, "consumerEnabled", false);

        consumer.pollMessages();

        verifyNoInteractions(sqsClient);
        verifyNoInteractions(workerService);
    }

    @Test
    void pollMessagesShouldReceiveAndProcessValidMessage() throws Exception {
        String body = "{\"jobId\":123}";
        Message message = Message.builder()
                .body(body)
                .receiptHandle("receipt-123")
                .build();

        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder()
                        .messages(message)
                        .build());

        when(objectMapper.readTree(body)).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isIntegralNumber()).thenReturn(true);
        when(jobIdNode.canConvertToLong()).thenReturn(true);
        when(jobIdNode.asLong()).thenReturn(123L);

        consumer.pollMessages();

        verify(workerService).processJob(123L);
        verify(sqsClient).deleteMessage(argThat(
                (DeleteMessageRequest request) ->
                        QUEUE_URL.equals(request.queueUrl())
                                && "receipt-123".equals(request.receiptHandle())
        ));
    }

    @Test
    void pollMessagesShouldHandleEmptyQueue() {
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().build());

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldHandleReceiveException() {
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenThrow(new RuntimeException("SQS unavailable"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
    }

    @Test
    void pollMessagesShouldRejectMissingJobId() throws Exception {
        Message message = createMessage("{}");
        JsonNode json = mock(JsonNode.class);

        mockReceivedMessage(message);
        when(objectMapper.readTree("{}")).thenReturn(json);
        when(json.get("jobId")).thenReturn(null);

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldRejectNonIntegralJobId() throws Exception {
        String body = "{\"jobId\":12.5}";
        Message message = createMessage(body);
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        mockReceivedMessage(message);
        when(objectMapper.readTree(body)).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isIntegralNumber()).thenReturn(false);

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldRejectJobIdThatCannotConvertToLong() throws Exception {
        String body = "{\"jobId\":999999999999999999999999999}";
        Message message = createMessage(body);
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        mockReceivedMessage(message);
        when(objectMapper.readTree(body)).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isIntegralNumber()).thenReturn(true);
        when(jobIdNode.canConvertToLong()).thenReturn(false);

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldRejectZeroOrNegativeJobId() throws Exception {
        String body = "{\"jobId\":0}";
        Message message = createMessage(body);
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        mockReceivedMessage(message);
        when(objectMapper.readTree(body)).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isIntegralNumber()).thenReturn(true);
        when(jobIdNode.canConvertToLong()).thenReturn(true);
        when(jobIdNode.asLong()).thenReturn(0L);

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldNotDeleteMessageWhenWorkerFails() throws Exception {
        String body = "{\"jobId\":123}";
        Message message = createMessage(body);
        mockValidJson(body, 123L);
        mockReceivedMessage(message);

        doThrow(new RuntimeException("Worker failed"))
                .when(workerService).processJob(123L);

        consumer.pollMessages();

        verify(workerService).processJob(123L);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldNotDeleteMessageWhenJsonParsingFails() throws Exception {
        String body = "invalid-json";
        Message message = createMessage(body);

        mockReceivedMessage(message);
        when(objectMapper.readTree(body))
                .thenThrow(new RuntimeException("Invalid JSON"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void pollMessagesShouldHandleDeleteMessageFailure() throws Exception {
        String body = "{\"jobId\":123}";
        Message message = createMessage(body);
        mockValidJson(body, 123L);
        mockReceivedMessage(message);

        when(sqsClient.deleteMessage(any(DeleteMessageRequest.class)))
                .thenThrow(new RuntimeException("Delete failed"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verify(workerService).processJob(123L);
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    private Message createMessage(String body) {
        return Message.builder()
                .body(body)
                .receiptHandle("receipt-123")
                .build();
    }

    private void mockReceivedMessage(Message message) {
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder()
                        .messages(message)
                        .build());
    }

    private void mockValidJson(String body, long jobId) throws Exception {
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        when(objectMapper.readTree(body)).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isIntegralNumber()).thenReturn(true);
        when(jobIdNode.canConvertToLong()).thenReturn(true);
        when(jobIdNode.asLong()).thenReturn(jobId);
    }
}
