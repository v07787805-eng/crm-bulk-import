
package com.crm.importapi.config;

import org.junit.jupiter.api.Test;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;

import static org.junit.jupiter.api.Assertions.*;

class SqsConfigTest {

    private final SqsConfig sqsConfig = new SqsConfig();

    @Test
    void constructorShouldCreateConfigInstance() {
        assertNotNull(sqsConfig);
    }

    @Test
    void sqsClientShouldCreateClientForConfiguredRegion() {

        SqsClient client = sqsConfig.sqsClient("ap-southeast-2");

        try {
            assertNotNull(client);
            assertEquals(
                    Region.AP_SOUTHEAST_2,
                    client.serviceClientConfiguration().region()
            );
        } finally {
            client.close();
        }
    }
}
