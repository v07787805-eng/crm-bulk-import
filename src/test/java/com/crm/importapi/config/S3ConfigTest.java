
package com.crm.importapi.config;

import org.junit.jupiter.api.Test;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import static org.junit.jupiter.api.Assertions.*;

class S3ConfigTest {

    private final S3Config s3Config = new S3Config();

    @Test
    void constructorShouldCreateConfigInstance() {
        assertNotNull(s3Config);
    }

    @Test
    void s3ClientShouldCreateClientForConfiguredRegion() {

        S3Client client = s3Config.s3Client("ap-southeast-2");

        try {
            assertNotNull(client);

            assertEquals(
                    Region.AP_SOUTHEAST_2,
                    client.serviceClientConfiguration().region()
            );
            assertEquals(
                    java.time.Duration.ofSeconds(120),
                    client.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().orElse(null)
            );
            assertEquals(
                    java.time.Duration.ofSeconds(30),
                    client.serviceClientConfiguration().overrideConfiguration().apiCallAttemptTimeout().orElse(null)
            );

        } finally {
            client.close();
        }
    }
}
