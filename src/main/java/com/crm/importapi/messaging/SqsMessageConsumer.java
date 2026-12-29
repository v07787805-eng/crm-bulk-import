
package com.crm.importapi.messaging;

import com.crm.importapi.service.ImportJobWorkerService;
import com.crm.importapi.service.WorkerCapacityExhaustedException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

@Component
@Profile("aws")
public class SqsMessageConsumer {

    private static final Logger log =
            LoggerFactory.getLogger(SqsMessageConsumer.class);

    @Value("${app.messaging.sqs.consumer.enabled:true}")
    private boolean consumerEnabled;
    private final SqsClient sqsClient;
    private final ImportJobWorkerService workerService;
    private final ObjectMapper objectMapper;
    private final String queueUrl;
    private final int visibilityTimeoutSeconds;
    private volatile boolean acceptingWork = true;

    public SqsMessageConsumer(
            SqsClient sqsClient,
            ImportJobWorkerService workerService,
            ObjectMapper objectMapper,
            @Value("${app.messaging.sqs.queue-url}") String queueUrl
    ) {
        this(sqsClient, workerService, objectMapper, queueUrl, 300);
    }

    @Autowired
    public SqsMessageConsumer(
            SqsClient sqsClient,
            ImportJobWorkerService workerService,
            ObjectMapper objectMapper,
            @Value("${app.messaging.sqs.queue-url}") String queueUrl,
            @Value("${app.messaging.sqs.visibility-timeout-seconds:300}") int visibilityTimeoutSeconds
    ) {
        this.sqsClient = sqsClient;
        this.workerService = workerService;
        this.objectMapper = objectMapper;
        this.queueUrl = queueUrl;
        this.visibilityTimeoutSeconds = visibilityTimeoutSeconds;
    }

    @PreDestroy
    public void onShutdown() {
        this.acceptingWork = false;
    }

    @Scheduled(fixedDelay = 1000)
    public void pollMessages() {

        if (!consumerEnabled || !acceptingWork) {
            return;
        }

        try {
            ReceiveMessageRequest request =
                    ReceiveMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .maxNumberOfMessages(5)
                            .waitTimeSeconds(10)
                            .visibilityTimeout(visibilityTimeoutSeconds)
                            .build();

            for (Message message :
                    sqsClient.receiveMessage(request).messages()) {
                if (!acceptingWork) {
                    break;
                }
                processMessage(message);
            }

        } catch (Exception exception) {
            log.error("Failed to poll messages from SQS.", exception);
        }
    }

    private void processMessage(Message message) {

        try {
            var json = objectMapper.readTree(message.body());
            var jobIdNode = json.get("jobId");

            if (jobIdNode == null
                    || !jobIdNode.isIntegralNumber()
                    || !jobIdNode.canConvertToLong()
                    || jobIdNode.asLong() <= 0) {
                throw new IllegalArgumentException(
                        "Message does not contain a valid jobId."
                );
            }

            Long jobId = jobIdNode.asLong();

            workerService.processJob(jobId);

            sqsClient.deleteMessage(
                    DeleteMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .receiptHandle(message.receiptHandle())
                            .build()
            );

            log.info("Successfully acknowledged SQS message for job {}", jobId);

        } catch (WorkerCapacityExhaustedException exception) {
            log.warn("Worker capacity exhausted; leaving SQS message in queue for redelivery: {}", exception.getMessage());
        } catch (Exception exception) {
            log.error(
                    "Failed to process SQS message. Message will be retried.",
                    exception
            );
        }
    }
}
