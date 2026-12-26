package com.gridweaver.model;

/** Power moved over a tie-line from one zone to another. */
public record PowerFlow(String from, String to, double kw) {}
