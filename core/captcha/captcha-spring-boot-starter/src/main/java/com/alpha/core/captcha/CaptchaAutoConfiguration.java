package com.alpha.core.captcha;

import com.alpha.core.captcha.provider.ImageNumberChallengeProvider;
import com.alpha.core.captcha.provider.ItemClickChallengeProvider;
import com.alpha.core.captcha.provider.SliderPuzzleChallengeProvider;
import com.alpha.core.captcha.store.InMemoryCaptchaStoreAdapter;
import com.alpha.core.captcha.store.RedisCaptchaStoreAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

@AutoConfiguration
@EnableConfigurationProperties(HumanVerifyProperties.class)
public class CaptchaAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(name = "imageNumberChallengeProvider")
  public ImageNumberChallengeProvider imageNumberChallengeProvider() {
    return new ImageNumberChallengeProvider();
  }

  @Bean
  @ConditionalOnMissingBean(name = "sliderPuzzleChallengeProvider")
  public SliderPuzzleChallengeProvider sliderPuzzleChallengeProvider() {
    return new SliderPuzzleChallengeProvider();
  }

  @Bean
  @ConditionalOnMissingBean(name = "itemClickChallengeProvider")
  public ItemClickChallengeProvider itemClickChallengeProvider() {
    return new ItemClickChallengeProvider();
  }

  @Bean
  @ConditionalOnMissingBean(CaptchaStorePort.class)
  public CaptchaStorePort inMemoryCaptchaStorePort() {
    return new InMemoryCaptchaStoreAdapter();
  }

  @Bean
  @ConditionalOnMissingBean
  public HumanChallengeService humanChallengeService(
      HumanVerifyProperties properties,
      CaptchaStorePort store,
      List<HumanChallengeProvider> providers) {
    return new HumanChallengeService(properties, store, providers);
  }

  @Bean
  @ConditionalOnMissingBean
  public HumanVerifyAspect humanVerifyAspect(HumanChallengeService challengeService) {
    return new HumanVerifyAspect(challengeService);
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(StringRedisTemplate.class)
  static class RedisStoreConfig {
    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean(CaptchaStorePort.class)
    public CaptchaStorePort redisCaptchaStorePort(
        StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
      return new RedisCaptchaStoreAdapter(redisTemplate, objectMapper);
    }
  }
}
