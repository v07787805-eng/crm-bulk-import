
package com.crm.importapi.messaging;

import com.crm.importapi.service.ImportJobWorkerService;
import com.crm.importapi.service.WorkerCapacityExhaustedException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class SqsMessageConsumerEdgeCasesTest {

    private static final String QUEUE_URL = "https://sqs/q";

    private SqsClient sqsClient;
    private ImportJobWorkerService workerService;
    private SqsMessageConsumer consumer;

    private void setUp(boolean enabled) {
        sqsClient = mock(SqsClient.class);
        workerService = mock(ImportJobWorkerService.class);

        consumer = new SqsMessageConsumer(
                sqsClient,
                workerService,
                new ObjectMapper(),
                QUEUE_URL
        );

        ReflectionTestUtils.setField(
                consumer, "consumerEnabled", enabled
        );
    }

    private Message message(String body, String receipt) {
        return Message.builder()
                .body(body)
                .receiptHandle(receipt)
                .build();
    }

    private void mockMessages(Message... messages) {
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(
                        ReceiveMessageResponse.builder()
                                .messages(List.of(messages))
                                .build()
                );
    }

    @Test
    void shouldReturnImmediatelyWhenConsumerDisabled() {
        setUp(false);

        consumer.pollMessages();

        verifyNoInteractions(sqsClient, workerService);
    }

    @Test
    void shouldProcessValidMessageAndDeleteIt() {
        setUp(true);
        mockMessages(message("{\"jobId\":123}", "receipt-123"));

        consumer.pollMessages();

        verify(workerService).processJob(123L);
        verify(sqsClient).deleteMessage(argThat(
                (DeleteMessageRequest request) ->
                        QUEUE_URL.equals(request.queueUrl())
                                && "receipt-123".equals(
                                request.receiptHandle()
                        )
        ));
    }

    @Test
    void shouldHandleEmptyQueue() {
        setUp(true);
        mockMessages();

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldHandleReceiveMessageException() {
        setUp(true);

        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenThrow(new RuntimeException("SQS unavailable"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
    }

    @Test
    void shouldRejectMissingJobId() {
        setUp(true);
        mockMessages(message("{}", "receipt-1"));

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldRejectNonIntegralJobId() {
        setUp(true);
        mockMessages(message("{\"jobId\":12.5}", "receipt-2"));

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldRejectJobIdThatCannotConvertToLong() {
        setUp(true);
        mockMessages(message(
                "{\"jobId\":999999999999999999999999999999}",
                "receipt-3"
        ));

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldRejectZeroJobId() {
        setUp(true);
        mockMessages(message("{\"jobId\":0}", "receipt-4"));

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldRejectNegativeJobId() {
        setUp(true);
        mockMessages(message("{\"jobId\":-10}", "receipt-5"));

        consumer.pollMessages();

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldHandleInvalidJson() {
        setUp(true);
        mockMessages(message("invalid-json", "receipt-6"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verifyNoInteractions(workerService);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldNotDeleteMessageWhenWorkerFails() {
        setUp(true);
        mockMessages(message("{\"jobId\":123}", "receipt-7"));

        doThrow(new RuntimeException("Worker failed"))
                .when(workerService).processJob(123L);

        consumer.pollMessages();

        verify(workerService).processJob(123L);
        verify(sqsClient, never())
                .deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldHandleDeleteMessageFailure() {
        setUp(true);
        mockMessages(message("{\"jobId\":123}", "receipt-8"));

        when(sqsClient.deleteMessage(any(DeleteMessageRequest.class)))
                .thenThrow(new RuntimeException("Delete failed"));

        assertDoesNotThrow(() -> consumer.pollMessages());

        verify(workerService).processJob(123L);
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldStopAcceptingNewMessagesAfterShutdownAndUseConfiguredVisibilityTimeout() {
        sqsClient = mock(SqsClient.class);
        workerService = mock(ImportJobWorkerService.class);
        consumer = new SqsMessageConsumer(
                sqsClient, workerService, new ObjectMapper(), QUEUE_URL, 600
        );
        ReflectionTestUtils.setField(consumer, "consumerEnabled", true);

        mockMessages(message("{\"jobId\":1}", "r1"), message("{\"jobId\":2}", "r2"));
        doAnswer(inv -> {
            consumer.onShutdown();
            return null;
        }).when(workerService).processJob(1L);

        consumer.pollMessages();

        verify(sqsClient).receiveMessage(argThat((ReceiveMessageRequest req) ->
                Integer.valueOf(600).equals(req.visibilityTimeout())));
        verify(workerService).processJob(1L);
        verify(workerService, never()).processJob(2L);

        consumer.pollMessages();
        verify(sqsClient, times(1)).receiveMessage(any(ReceiveMessageRequest.class));
    }

    @Test
    void shouldLeaveSqsMessageInQueueWhenWorkerCapacityIsExhausted() {
        setUp(true);
        mockMessages(message("{\"jobId\":55}", "r-busy"));
        doThrow(new WorkerCapacityExhaustedException("Worker busy"))
                .when(workerService).processJob(55L);

        consumer.pollMessages();

        verify(workerService).processJob(55L);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }
}
