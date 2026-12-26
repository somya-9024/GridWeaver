package com.gridweaver;

import com.gridweaver.config.GridProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(GridProperties.class)
public class GridWeaverApplication {
  public static void main(String[] args) {
    SpringApplication.run(GridWeaverApplication.class, args);
  }
}
