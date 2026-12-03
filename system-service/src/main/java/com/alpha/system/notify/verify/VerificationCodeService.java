package com.alpha.system.notify.verify;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.NotificationDispatcher;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.NotifyStateStorePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * 统一场景化验证码中心：
 * 1. 按 scene 独立配置长度、字符集（纯数字/字母数字）、有效期、冷却间隔、最大试错次数与挡板固定码；
 * 2. 强制按 scene+target、IP、userId 多维度校验冷却间隔防重复生成；
 * 3. 委托 NotificationDispatcher 通过 SMS/EMAIL 发送（自动受发送频控保护），校验失败超限立即作废防爆破。
 */
@Service
public class VerificationCodeService {

  private static final Logger log = LoggerFactory.getLogger(VerificationCodeService.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String DIGITS = "0123456789";
  private static final String ALPHANUM = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private final NotificationGovernanceProperties props;
  private final NotifyStateStorePort stateStore;
  private final NotificationDispatcher dispatcher;

  public VerificationCodeService(
      NotificationGovernanceProperties props,
      NotifyStateStorePort stateStore,
      NotificationDispatcher dispatcher) {
    this.props = props;
    this.stateStore = stateStore;
    this.dispatcher = dispatcher;
  }

  private static String randomCode(String codeType, int length) {
    String dict = "ALPHANUMERIC".equalsIgnoreCase(codeType) ? ALPHANUM : DIGITS;
    int len = Math.max(4, Math.min(length, 12));
    StringBuilder sb = new StringBuilder(len);
    for (int i = 0; i < len; i++) {
      sb.append(dict.charAt(RANDOM.nextInt(dict.length())));
    }
    return sb.toString();
  }

  private static String codeKey(String scene, String target) {
    return "verify:code:" + scene + ":" + target;
  }

  private static String attemptKey(String scene, String target) {
    return "verify:attempts:" + scene + ":" + target;
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return code;
      }

      @Override
      public String message() {
        return msg;
      }
    };
  }

  public SystemDtos.SendVerifyCodeResponse sendCode(SystemDtos.SendVerifyCodeRequest req) {
    String scene = (req.scene() == null || req.scene().isBlank()) ? "LOGIN" : req.scene().trim().toUpperCase();
    NotificationChannel channel = req.channel() != null ? req.channel() : NotificationChannel.SMS;
    if (channel == NotificationChannel.SITE_MESSAGE) {
      throw new BusinessException(err("VERIFY_CHANNEL_INVALID", "验证码仅支持短信或邮件带外发送"));
    }
    if (req.target() == null || req.target().isBlank()) {
      throw new BusinessException(err("VERIFY_TARGET_MISSING", "接收账号/手机号/邮箱不能为空"));
    }
    String target = req.target().trim();
    NotificationGovernanceProperties.VerifySceneRule rule = props.resolveSceneRule(scene);

    // 1. 多维度重发冷却校验（同场景+目标、同IP、同用户）
    long cd = rule.getCooldownSeconds();
    if (cd > 0) {
      Duration cdTtl = Duration.ofSeconds(cd);
      if (!stateStore.setIfAbsent("verify:cd:" + scene + ":" + target, "1", cdTtl)) {
        throw new BusinessException(err("VERIFY_COOLDOWN", "操作过于频繁，请在 " + cd + " 秒后重试"));
      }
      if (req.clientIp() != null && !req.clientIp().isBlank()
          && !stateStore.setIfAbsent("verify:cd:ip:" + scene + ":" + req.clientIp().trim(), "1", cdTtl)) {
        throw new BusinessException(err("VERIFY_COOLDOWN_IP", "当前 IP 请求验证码过于频繁，请稍后再试"));
      }
      if (req.userId() != null && !req.userId().isBlank()
          && !stateStore.setIfAbsent("verify:cd:user:" + scene + ":" + req.userId().trim(), "1", cdTtl)) {
        throw new BusinessException(err("VERIFY_COOLDOWN_USER", "当前用户请求验证码过于频繁，请稍后再试"));
      }
    }

    // 2. 生成验证码（若当前场景或全局启用挡板，则使用固定测试码）
    boolean mockOn = rule.getMockEnabled() != null ? rule.getMockEnabled() : props.getMock().isEnabled();
    String fixedCode = (rule.getMockFixedCode() != null && !rule.getMockFixedCode().isBlank())
        ? rule.getMockFixedCode()
        : props.getMock().getFixedCode();
    String code = mockOn ? fixedCode : randomCode(rule.getCodeType(), rule.getLength());

    Duration ttl = Duration.ofSeconds(Math.max(30, rule.getTtlSeconds()));
    String codeKey = codeKey(scene, target);
    stateStore.set(codeKey, code, ttl);
    stateStore.delete(attemptKey(scene, target));

    // 3. 通过统一通知分发器发出（自动走 SMS/EMAIL 外部端口或挡板 + 频控）
    List<SystemDtos.ChannelDispatchResult> res = dispatcher.dispatch(new SystemDtos.SendNotificationRequest(
        req.userId(),
        target,
        "INTERNET",
        Set.of(channel),
        "VERIFY_CODE",
        "安全验证码（" + scene + "）",
        "您的验证码为 " + code + "，有效期 " + (rule.getTtlSeconds() / 60) + " 分钟，请勿泄露。",
        scene + ":" + target));

    SystemDtos.ChannelDispatchResult first = res.get(0);
    if (!"SENT".equals(first.status())) {
      throw new BusinessException(err("VERIFY_SEND_FAILED", first.detail()));
    }
    log.info("验证码已生成并投递: scene={}, channel={}, target={}, mock={}, ttl={}s",
        scene, channel, target, mockOn, rule.getTtlSeconds());
    return new SystemDtos.SendVerifyCodeResponse(
        scene, target, rule.getTtlSeconds(), cd);
  }

  public SystemDtos.VerifyCodeCheckResponse verifyCode(SystemDtos.VerifyCodeCheckRequest req) {
    String scene = (req.scene() == null || req.scene().isBlank()) ? "LOGIN" : req.scene().trim().toUpperCase();
    String target = req.target() == null ? "" : req.target().trim();
    String input = req.code() == null ? "" : req.code().trim();
    NotificationGovernanceProperties.VerifySceneRule rule = props.resolveSceneRule(scene);

    String codeKey = codeKey(scene, target);
    String attemptKey = attemptKey(scene, target);
    String stored = stateStore.get(codeKey).orElse(null);

    if (stored == null) {
      return new SystemDtos.VerifyCodeCheckResponse(false, "验证码不存在或已过期");
    }
    if (stored.equalsIgnoreCase(input)) {
      if (req.consume()) {
        stateStore.delete(codeKey);
        stateStore.delete(attemptKey);
      }
      return new SystemDtos.VerifyCodeCheckResponse(true, "OK");
    }

    long attempts = stateStore.incrementWithTtl(attemptKey, Duration.ofSeconds(Math.max(30, rule.getTtlSeconds())));
    if (attempts >= rule.getMaxVerifyAttempts()) {
      stateStore.delete(codeKey);
      stateStore.delete(attemptKey);
      return new SystemDtos.VerifyCodeCheckResponse(false, "验证码错误次数过多已失效，请重新获取");
    }
    return new SystemDtos.VerifyCodeCheckResponse(false, "验证码错误");
  }
}
