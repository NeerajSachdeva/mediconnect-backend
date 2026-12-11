package com.mediconnect.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Registers in-memory adapters only when local mode is explicitly selected in test or development. Production is
 * excluded even if a deployment accidentally sets {@code mediconnect.integrations.mode=local}; without production
 * adapters, required provider interfaces remain unsatisfied and application startup fails.
 */
@Configuration
@Profile({"test", "development"})
@ConditionalOnProperty(name = "mediconnect.integrations.mode", havingValue = "local")
public class LocalIntegrationConfiguration {

    @Bean
    LocalSmsGateway smsGateway() {
        return new LocalSmsGateway();
    }

    @Bean
    LocalPushGateway pushGateway() {
        return new LocalPushGateway();
    }

    @Bean
    LocalSchedulingService schedulingService() {
        return new LocalSchedulingService();
    }

    @Bean
    LocalCareCoordinatorService careCoordinatorService() {
        return new LocalCareCoordinatorService();
    }

    @Bean
    LocalConsentPort consentPort() {
        return new LocalConsentPort();
    }
}
