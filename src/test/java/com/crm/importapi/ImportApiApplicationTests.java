
package com.crm.importapi;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(
		webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = {
				"app.jwt.secret=${TEST_JWT_SECRET:test-only-secret-key-for-context-load-testing-1234567890}"
		}
)
@ActiveProfiles("local")
class ImportApiApplicationTests {

	@Test
	void contextLoads() {
	}
}
