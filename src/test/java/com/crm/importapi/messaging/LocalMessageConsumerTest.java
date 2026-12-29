
package com.crm.importapi.messaging;

import com.crm.importapi.service.ImportJobWorkerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocalMessageConsumerTest {

    private ImportJobWorkerService workerService;
    private ObjectMapper objectMapper;
    private LocalMessageConsumer consumer;

    @BeforeEach
    void setUp() {
        workerService = mock(ImportJobWorkerService.class);
        objectMapper = mock(ObjectMapper.class);
        consumer = new LocalMessageConsumer(workerService, objectMapper);
    }

    @Test
    void consumeShouldProcessValidJobId() throws Exception {
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        when(objectMapper.readTree("{\"jobId\":123}")).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isNumber()).thenReturn(true);
        when(jobIdNode.asLong()).thenReturn(123L);

        assertDoesNotThrow(() -> consumer.consume("{\"jobId\":123}"));

        verify(workerService).processJob(123L);
    }

    @Test
    void consumeShouldRejectMissingJobId() throws Exception {
        JsonNode json = mock(JsonNode.class);

        when(objectMapper.readTree("{}")).thenReturn(json);
        when(json.get("jobId")).thenReturn(null);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> consumer.consume("{}")
        );

        assertEquals(
                "Failed to consume import message: {}",
                exception.getMessage()
        );
        assertInstanceOf(IllegalArgumentException.class, exception.getCause());

        verifyNoInteractions(workerService);
    }

    @Test
    void consumeShouldRejectNonNumericJobId() throws Exception {
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        when(objectMapper.readTree("{\"jobId\":\"123\"}")).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isNumber()).thenReturn(false);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> consumer.consume("{\"jobId\":\"123\"}")
        );

        assertInstanceOf(IllegalArgumentException.class, exception.getCause());
        verifyNoInteractions(workerService);
    }

    @Test
    void consumeShouldWrapJsonParsingException() throws Exception {
        when(objectMapper.readTree("invalid-json"))
                .thenThrow(new RuntimeException("Invalid JSON"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> consumer.consume("invalid-json")
        );

        assertEquals(
                "Failed to consume import message: invalid-json",
                exception.getMessage()
        );
        assertEquals("Invalid JSON", exception.getCause().getMessage());

        verifyNoInteractions(workerService);
    }

    @Test
    void consumeShouldWrapWorkerException() throws Exception {
        JsonNode json = mock(JsonNode.class);
        JsonNode jobIdNode = mock(JsonNode.class);

        when(objectMapper.readTree("{\"jobId\":123}")).thenReturn(json);
        when(json.get("jobId")).thenReturn(jobIdNode);
        when(jobIdNode.isNumber()).thenReturn(true);
        when(jobIdNode.asLong()).thenReturn(123L);

        doThrow(new RuntimeException("Worker failed"))
                .when(workerService).processJob(123L);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> consumer.consume("{\"jobId\":123}")
        );

        assertEquals(
                "Failed to consume import message: {\"jobId\":123}",
                exception.getMessage()
        );
        assertEquals("Worker failed", exception.getCause().getMessage());
    }
}
