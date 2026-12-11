package com.mediconnect.recovery;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers recovery configuration properties. */
@Configuration
@EnableConfigurationProperties({NoShowScanProperties.class, RecoveryProperties.class})
public class RecoveryConfiguration {
}
