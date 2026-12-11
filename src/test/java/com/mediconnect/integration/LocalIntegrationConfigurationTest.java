package com.mediconnect.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class LocalIntegrationConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(LocalIntegrationConfiguration.class)
            .withPropertyValues("mediconnect.integrations.mode=local");

    @Test
    void registersLocalAdaptersOnlyForExplicitDevelopmentProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("development"))
                .run(context -> {
                    assertThat(context).hasSingleBean(SmsGateway.class);
                    assertThat(context).hasSingleBean(PushGateway.class);
                    assertThat(context).hasSingleBean(SchedulingService.class);
                    assertThat(context).hasSingleBean(ConsentPort.class);
                    assertThat(context).hasSingleBean(CareCoordinatorService.class);
                });
    }

    @Test
    void registersLocalAdaptersOnlyForExplicitTestProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
                .run(context -> {
                    assertThat(context).hasSingleBean(SmsGateway.class);
                    assertThat(context).hasSingleBean(PushGateway.class);
                    assertThat(context).hasSingleBean(SchedulingService.class);
                    assertThat(context).hasSingleBean(ConsentPort.class);
                    assertThat(context).hasSingleBean(CareCoordinatorService.class);
                });
    }

    @Test
    void neverRegistersLocalAdaptersForProductionProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("production"))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(SmsGateway.class);
                    assertThat(context).doesNotHaveBean(PushGateway.class);
                    assertThat(context).doesNotHaveBean(SchedulingService.class);
                    assertThat(context).doesNotHaveBean(ConsentPort.class);
                    assertThat(context).doesNotHaveBean(CareCoordinatorService.class);
                });
    }

    @Test
    void doesNotRegisterLocalAdaptersWhenModeIsNotExplicit() {
        new ApplicationContextRunner()
                .withUserConfiguration(LocalIntegrationConfiguration.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("development"))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(SmsGateway.class);
                    assertThat(context).doesNotHaveBean(PushGateway.class);
                    assertThat(context).doesNotHaveBean(SchedulingService.class);
                    assertThat(context).doesNotHaveBean(ConsentPort.class);
                    assertThat(context).doesNotHaveBean(CareCoordinatorService.class);
                });
    }
}
