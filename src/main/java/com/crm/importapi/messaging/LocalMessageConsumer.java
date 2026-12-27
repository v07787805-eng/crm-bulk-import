
package com.crm.importapi.messaging;

import com.crm.importapi.service.ImportJobWorkerService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class LocalMessageConsumer {

    private final ImportJobWorkerService importJobWorkerService;
    private final ObjectMapper objectMapper;

    public LocalMessageConsumer(
            ImportJobWorkerService importJobWorkerService,
            ObjectMapper objectMapper
    ) {
        this.importJobWorkerService = importJobWorkerService;
        this.objectMapper = objectMapper;
    }

    public void consume(String message) {

        try {
            JsonNode json = objectMapper.readTree(message);

            JsonNode jobIdNode = json.get("jobId");

            if (jobIdNode == null || !jobIdNode.isNumber()) {
                throw new IllegalArgumentException(
                        "Message does not contain a valid jobId."
                );
            }

            Long jobId = jobIdNode.asLong();

            importJobWorkerService.processJob(jobId);

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Failed to consume import message: " + message,
                    exception
            );
        }
    }
}
