package com.alpha.core.auth.starter;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.cache.api.CacheClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
public class AuthSdkAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public StpChannelManager stpChannelManager() {
    return new StpChannelManager();
  }

  @Bean
  @ConditionalOnMissingBean(AuthContextAccessor.class)
  public AuthContextAccessor authContextAccessor(StpChannelManager channelManager) {
    return new SaTokenAuthContextAccessor(channelManager);
  }

  @Bean
  @ConditionalOnMissingBean
  public PlanScopeAspect planScopeAspect(AuthContextAccessor authContextAccessor) {
    return new PlanScopeAspect(authContextAccessor);
  }

  @Bean
  @ConditionalOnMissingBean
  public ReplayProtectionAspect replayProtectionAspect(ObjectProvider<CacheClient> cacheProvider) {
    return new ReplayProtectionAspect(cacheProvider.getIfAvailable());
  }
}
