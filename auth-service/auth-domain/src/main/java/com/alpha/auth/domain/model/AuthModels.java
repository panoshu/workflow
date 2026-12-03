package com.alpha.auth.domain.model;

import com.alpha.core.auth.api.ChannelType;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 认证与权限领域模型及核心端口定义（零基础设施依赖）。
 */
public final class AuthModels {
  private AuthModels() {
  }

  /**
   * 支持的登录凭据模式
   */
  public enum LoginMode {
    /**
     * 用户名 + 密码 + 短信/动态口令
     */
    SMS_PWD,
    /**
     * 用户名 + 密码 + 个人UKEY签名
     */
    UKEY_PWD,
    /**
     * 企业UKEY（解析企业客户号） + 经办人手机号（无需输入用户名）
     */
    ENTERPRISE_UKEY_MOBILE,
    /**
     * 移动端扫码确认登录
     */
    QR_CODE
  }

  /**
   * 登录密码字段 SM2 解密端口（如密码以 SM2: 开头则解密，受 require-encrypted 开关约束）
   */
  public interface PasswordDecryptorPort {
    String decryptIfEncrypted(String rawPassword);
  }

  /**
   * 密码单向加盐摘要与校验端口（生产使用 Kona SM3 + 随机盐，避免明文比对与存储）
   */
  public interface PasswordEncoderPort {
    String encode(String rawPassword);

    boolean matches(String rawPassword, String encodedHash);
  }

  /**
   * 短信/动态口令核验端口
   */
  public interface SmsVerifierPort {
    boolean verify(String username, String smsCode);
  }

  /**
   * UKEY 验签端口（支持个人UKEY与企业UKEY客户号解析）
   */
  public interface UkeyVerifierPort {
    boolean verify(String username, String signature);

    /**
     * 校验企业UKEY并解析其归属的企业客户号
     */
    UkeyVerificationResult verifyEnterpriseUkey(String signature);
  }

  /**
   * 外部人脸识别二维码生成端口
   */
  public interface FaceVerificationPort {
    FaceChallenge createFaceChallenge(String userId, ChannelType channel);
  }

  /**
   * 领域事件发布端口（供站内信、监控等下游监听）
   */
  public interface AuthEventPublisherPort {
    void publish(Object event);
  }

  /**
   * 预认证临时会话存储端口（隔离底层 Redis/SaTokenDao）
   */
  public interface PreAuthSessionStorePort {
    void save(PreAuthSession session, long ttlSeconds);

    PreAuthSession find(String preAuthToken);

    void delete(String preAuthToken);
  }

  /**
   * 扫码登录票据存储端口（隔离底层 Redis/SaTokenDao）
   */
  public interface QrTicketStorePort {
    void save(QrTicketState state, long ttlSeconds);

    QrTicketState find(String qrTicket);

    void delete(String qrTicket);
  }

  /**
   * 登录失败次数计数与锁定窗口存储端口
   */
  public interface LoginFailureCounterPort {
    int incrementFailure(String lockKey, long windowSeconds);

    int getFailureCount(String lockKey);

    void resetFailure(String lockKey);
  }

  /**
   * 认证与权限仓储端口
   */
  public interface AuthRepository {
    SysUser findUserByUsernameAndChannel(String username, ChannelType channel);

    SysUser findUserByMobileAndChannel(String mobile, ChannelType channel);

    SysUser findUserById(String userId);

    void saveUserAndPlanRoles(SysUser user, List<String> planCodes, String roleCode);

    void updateUserEnabled(String userId, boolean enabled);

    void updateUserFaceVerifiedAt(String userId, Instant verifiedAt);

    CustomerChannelConfig findCustomerConfig(String customerCode);

    void saveCustomerConfig(CustomerChannelConfig cfg);

    void updateCustomerAgreement(String customerCode, String version, String userId, Instant acceptedAt);

    PlanMetadata findPlan(String planCode);

    void savePlan(PlanMetadata plan);

    List<PlanMetadata> findAllPlans();

    List<PlanMetadata> findDirectPlansForUser(String userId);

    List<SysMenu> findMenusByChannel(ChannelType channel);

    Set<String> findUserPermissionsOnPlan(String userId, String planCode);

    Set<String> findUserRolesOnPlan(String userId, String planCode);

    Set<String> findRolePermissions(String roleCode);

    void replaceUserRolesOnPlan(String userId, String planCode, Set<String> roleCodes);

    void replaceRolePermissions(String roleCode, Set<String> permissionCodes);

    List<PlanBizRule> findAllPlanBizRules();

    void saveDelegation(BizDelegation delegation);

    List<BizDelegation> findActiveDelegationsForUser(String userId, String currentPlanCode, Instant now);

    void saveLoginLog(LoginLogRecord record);

    List<LoginLogRecord> findRecentLoginLogs(int limit);

    void saveChangeAudit(ChangeAuditRecord record);

    List<ChangeAuditRecord> findRecentChangeAudits(String targetType, int limit);
  }

  /**
   * 系统用户（含互联网经办人、总部运营、网点柜员）
   */
  public record SysUser(
      String userId,
      String username,
      String passwordHash,
      ChannelType channel,
      String customerCode,
      String mobile,
      boolean enabled,
      Instant lastFaceVerifiedAt
  ) {
  }

  /**
   * 计划元数据
   */
  public record PlanMetadata(
      String planCode,
      String planName,
      String customerCode,
      String productCode,
      String operationMode,
      String accountManagerCode
  ) {
  }

  /**
   * 客户渠道开通及服务协议签署状态
   */
  public record CustomerChannelConfig(
      String customerCode,
      boolean internetEnabled,
      boolean branchEnabled,
      Set<String> allowedLoginModes,
      String acceptedAgreementVersion,
      String agreementAcceptedBy,
      Instant agreementAcceptedAt
  ) {
  }

  /**
   * 渠道与运作模式菜单
   */
  public record SysMenu(
      String menuCode,
      String menuName,
      String path,
      ChannelType channel,
      String operationMode,
      String permissionCode,
      boolean planRequired
  ) {
  }

  /**
   * 计划间业务代办授权
   */
  public record BizDelegation(
      String delegationId,
      String sourcePlanCode,
      String targetType,
      String targetId,
      Set<String> bizTypes,
      Instant validFrom,
      Instant validTo
  ) {
    public boolean isActiveAt(Instant now) {
      return !now.isBefore(validFrom) && !now.isAfter(validTo);
    }
  }

  /**
   * 计划业务准入规则（运作模式/账管人/产品/客户维度）
   */
  public record PlanBizRule(
      String ruleId,
      String matchDimension,
      String matchValue,
      Set<String> allowBizTypes,
      Set<String> denyBizTypes
  ) {
  }

  /**
   * 登录操作轨迹审计日志
   */
  public record LoginLogRecord(
      String loginTraceId,
      ChannelType channel,
      String loginMode,
      String userId,
      String usernameOrMobile,
      String customerCode,
      String stepTrace,
      String resultStatus,
      String failureReason,
      Instant occurredAt
  ) {
  }

  /**
   * 用户/角色/权限/配置变更历史流水
   */
  public record ChangeAuditRecord(
      String auditId,
      String targetType,
      String targetId,
      String action,
      String operatorId,
      String beforeJson,
      String afterJson,
      String remark,
      Instant occurredAt
  ) {
  }

  /**
   * UKEY 验签结果（企业UKEY可解析出绑定的企业客户号）
   */
  public record UkeyVerificationResult(boolean valid, String customerCode, String serialNo) {
  }

  /**
   * 外部人脸识别挑战信息
   */
  public record FaceChallenge(String challengeId, String qrCodeUrl) {
  }

  /**
   * 预认证临时会话（检查点挂起期间保存在缓存中，不具备正式访问权限）
   */
  public record PreAuthSession(
      String preAuthToken,
      ChannelType channel,
      String loginMode,
      String userId,
      String username,
      String customerCode,
      String tellerId,
      String targetPlanCode,
      boolean secondaryAuth,
      Set<String> completedCheckpoints,
      Instant createdAt
  ) {
  }

  /**
   * 扫码登录票据状态
   */
  public record QrTicketState(String qrTicket, String status, String confirmedUserId, Instant createdAt) {
  }

  /**
   * 认证域领域事件：登录成功/挂起/失败
   */
  public record LoginOutcomeEvent(
      String loginTraceId, ChannelType channel, String loginMode, String userId,
      String customerCode, String resultStatus, String detail, Instant occurredAt) {
  }

  /**
   * 认证域领域事件：用户/角色/权限/协议变更
   */
  public record AuthMetadataChangedEvent(
      String auditId, String targetType, String targetId, String action,
      String operatorId, String remark, Instant occurredAt) {
  }
}
