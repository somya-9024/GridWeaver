package com.gridweaver.kafka;

import com.gridweaver.config.GridProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@ConditionalOnProperty(name = "gridweaver.kafka.enabled", havingValue = "true")
public class KafkaTopicConfig {

  @Bean
  NewTopic telemetryTopic(GridProperties p) {
    return TopicBuilder.name(p.kafka().topic()).partitions(p.kafka().partitions()).replicas(1).build();
  }
}
