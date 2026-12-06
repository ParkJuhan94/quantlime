package com.quantlime.subscription.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SubscriptionAccessProperties.class)
public class SubscriptionAccessConfig {
}
