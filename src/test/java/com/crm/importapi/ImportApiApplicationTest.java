package com.crm.importapi;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

class ImportApiApplicationTest {

    @Test
    void mainShouldInvokeSpringApplicationRun() {
        String[] args = new String[]{"--spring.profiles.active=local"};
        try (MockedStatic<SpringApplication> mocked = mockStatic(SpringApplication.class)) {
            ConfigurableApplicationContext ctx = mock(ConfigurableApplicationContext.class);
            mocked.when(() -> SpringApplication.run(ImportApiApplication.class, args)).thenReturn(ctx);

            ImportApiApplication.main(args);

            mocked.verify(() -> SpringApplication.run(ImportApiApplication.class, args));
        }
    }
}
