
package com.crm.importapi.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

@Component
@Profile("aws")
public class SqsMessagePublisher implements MessagePublisher {

    private static final Logger log =
            LoggerFactory.getLogger(SqsMessagePublisher.class);

    private final SqsClient sqsClient;
    private final String queueUrl;

    public SqsMessagePublisher(
            SqsClient sqsClient,
            @Value("${app.messaging.sqs.queue-url}") String queueUrl
    ) {
        this.sqsClient = sqsClient;
        this.queueUrl = queueUrl;
    }

    @Override
    public void publish(String message) {

        SendMessageRequest request = SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody(message)
                .build();

        SendMessageResponse response =
                sqsClient.sendMessage(request);

        log.info(
                "Message published to SQS. Message ID: {}",
                response.messageId()
        );
    }
}
