package com.gridweaver.model;

public enum NodeType {
  SOLAR, BATTERY, CONSUMER;

  /** One-letter code used in compact dashboard messages (S / B / C). */
  public String code() {
    return name().substring(0, 1);
  }
}
