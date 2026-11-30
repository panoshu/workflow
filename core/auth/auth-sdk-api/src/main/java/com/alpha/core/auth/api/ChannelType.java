package com.alpha.core.auth.api;

public enum ChannelType {
  INTERNET("X-Internet-Token"),
  HQ("X-Hq-Token"),
  BRANCH("X-Branch-Token");

  private final String tokenHeader;

  ChannelType(String tokenHeader) {
    this.tokenHeader = tokenHeader;
  }

  public String tokenHeader() {
    return tokenHeader;
  }
}
