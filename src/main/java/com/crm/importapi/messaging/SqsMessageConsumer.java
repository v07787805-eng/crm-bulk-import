
package com.crm.importapi.messaging;
import org.springframework.beans.factory.annotation.Value;
import com.crm.importapi.service.ImportJobWorkerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    public SqsMessageConsumer(
            SqsClient sqsClient,
            ImportJobWorkerService workerService,
            ObjectMapper objectMapper,
            @Value("${app.messaging.sqs.queue-url}") String queueUrl
    ) {
        this.sqsClient = sqsClient;
        this.workerService = workerService;
        this.objectMapper = objectMapper;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelay = 1000)
    public void pollMessages() {

        if (!consumerEnabled) {
            return;
        }

        try {
            ReceiveMessageRequest request =
                    ReceiveMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .maxNumberOfMessages(5)
                            .waitTimeSeconds(10)
                            .visibilityTimeout(300)
                            .build();

            for (Message message :
                    sqsClient.receiveMessage(request).messages()) {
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

        } catch (Exception exception) {
            log.error(
                    "Failed to process SQS message. Message will be retried.",
                    exception
            );
        }
    }
}
