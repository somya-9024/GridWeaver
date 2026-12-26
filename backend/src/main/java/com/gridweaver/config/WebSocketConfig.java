package com.gridweaver.config;

import com.gridweaver.api.DashboardHub;
import com.gridweaver.api.WsIngestHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer, WebMvcConfigurer {

  private final DashboardHub hub;
  private final WsIngestHandler ingest;

  public WebSocketConfig(DashboardHub hub, WsIngestHandler ingest) {
    this.hub = hub;
    this.ingest = ingest;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry.addHandler(hub, "/ws/dashboard").setAllowedOriginPatterns("*");
    registry.addHandler(ingest, "/ws/ingest").setAllowedOriginPatterns("*");
  }

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry.addMapping("/api/**").allowedOriginPatterns("*").allowedMethods("GET", "POST");
  }

  @Bean
  ServletServerContainerFactoryBean webSocketContainer() {
    ServletServerContainerFactoryBean c = new ServletServerContainerFactoryBean();
    c.setMaxTextMessageBufferSize(1 << 20);
    c.setMaxSessionIdleTimeout(120_000L);
    return c;
  }
}
