package com.alpha.auth.application.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.strategy.PasswordSmsAuthenticator;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.alpha.core.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LoginExtensibilityAndLockTest {

  private AuthModels.AuthRepository repo;
  private StpChannelManager channelManager;
  private AuthApplicationService authService;
  private AtomicBoolean userEnabled;

  @BeforeEach
  void setUp() {
    userEnabled = new AtomicBoolean(true);
    repo = mock(AuthModels.AuthRepository.class);
    channelManager = mock(StpChannelManager.class);
    StpLogic logic = mock(StpLogic.class);
    SaSession tokenSession = mock(SaSession.class);
    when(channelManager.logic(any())).thenReturn(logic);
    when(logic.getTokenSession()).thenReturn(tokenSession);
    when(logic.getTokenName()).thenReturn("Authorization");
    when(logic.getTokenValue()).thenReturn("tok-1");

    when(repo.findUserByUsernameAndChannel("alice", ChannelType.INTERNET))
        .thenAnswer(inv -> new AuthModels.SysUser(
            "u-alice", "alice", "secret123", ChannelType.INTERNET,
            "CUST-1", "13800000001", userEnabled.get(), Instant.now()));
    when(repo.findUserById("u-alice"))
        .thenAnswer(inv -> new AuthModels.SysUser(
            "u-alice", "alice", "secret123", ChannelType.INTERNET,
            "CUST-1", "13800000001", userEnabled.get(), Instant.now()));
    when(repo.findCustomerConfig("CUST-1"))
        .thenReturn(new AuthModels.CustomerChannelConfig(
            "CUST-1", true, false, Set.of("SMS_PWD", "OIDC_SSO"), "v1", "u-alice", Instant.now()));

    org.mockito.Mockito.doAnswer(inv -> {
      userEnabled.set(inv.getArgument(1));
      return null;
    }).when(repo).updateUserEnabled(org.mockito.Mockito.eq("u-alice"), any(Boolean.class));

    // 自定义扩展登录方式（无需修改 LoginMode 枚举与 AuthApplicationService）
    CredentialAuthenticator customOidc = new CredentialAuthenticator() {
      @Override
      public String modeCode() {
        return "OIDC_SSO";
      }

      @Override
      public boolean supports(AuthCommand command) {
        return false;
      }

      @Override
      public AuthenticatedPrincipal authenticate(AuthCommand command) {
        String idToken = command.credential("idToken", null);
        if (!"valid-oidc-jwt".equals(idToken)) {
          throw new BusinessException(new com.alpha.core.exception.ErrorDefinition() {
            @Override
            public String code() {
              return "AUTH_BAD_CRED";
            }

            @Override
            public String message() {
              return "OIDC 令牌无效";
            }
          });
        }
        AuthModels.SysUser u = repo.findUserByUsernameAndChannel(
            command.credential("username", command.username()), command.channel());
        return new AuthenticatedPrincipal(u, null, "OIDC_SSO", "OIDC免密登录通过");
      }
    };

    PasswordSmsAuthenticator smsPwd = new PasswordSmsAuthenticator(
        repo, (u, code) -> "123456".equals(code),
        new CustomerChannelPolicyValidator(repo), new PasswordCredentialVerifier());

    authService = new AuthApplicationService(
        channelManager,
        mock(AuthContextAccessor.class),
        repo,
        List.of(smsPwd, customOidc),
        List.of(),
        event -> {
        },
        new ObjectMapper());
    authService.setLoginFailureLockService(
        new LoginFailureLockService(repo, channelManager, null, 3, 900));
  }

  @Test
  void shouldSupportPluggableCustomLoginModeViaCredentialsMapWithoutEnumChange() {
    AuthDtos.LoginResponse resp = authService.login(new AuthDtos.LoginRequest(
        ChannelType.INTERNET, "OIDC_SSO", "alice", null, null, null, null, null,
        Map.of("idToken", "valid-oidc-jwt")));
    assertThat(resp.status()).isEqualTo("SUCCESS");
    assertThat(resp.userId()).isEqualTo("u-alice");
  }

  @Test
  void shouldLockUserInDatabaseAfterMaxConsecutiveLoginFailures() {
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> authService.login(new AuthDtos.LoginRequest(
          ChannelType.INTERNET, "SMS_PWD", "alice", "wrong-pw", "123456", null, null, null)))
          .isInstanceOf(BusinessException.class);
    }

    // 达到 3 次失败后，必须调用仓储将数据库中用户状态改为 disabled，并记录审计流水
    verify(repo).updateUserEnabled("u-alice", false);
    assertThat(userEnabled.get()).isFalse();

    // 即使随后输入正确密码和验证码，也必须因账号已锁定被拒绝
    assertThatThrownBy(() -> authService.login(new AuthDtos.LoginRequest(
        ChannelType.INTERNET, "SMS_PWD", "alice", "secret123", "123456", null, null, null)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("锁定");
  }
}
