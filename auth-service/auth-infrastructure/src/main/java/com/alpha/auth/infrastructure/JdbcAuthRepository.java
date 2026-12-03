package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 基于 Spring JdbcClient 的认证与权限仓储实现（兼容 MySQL 8.4 与 H2 MySQL 模式）。
 */
@Repository
public class JdbcAuthRepository implements AuthModels.AuthRepository {

  private final JdbcClient jdbc;
  private final ObjectMapper objectMapper;

  public JdbcAuthRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  @Override
  public AuthModels.SysUser findUserByUsernameAndChannel(String username, ChannelType channel) {
    return jdbc.sql("""
            SELECT user_id, username, password_hash, channel, customer_code, mobile, enabled, last_face_verified_at
            FROM auth_sys_user
            WHERE username = :u AND channel = :c
            """)
        .param("u", username)
        .param("c", channel.name())
        .query((rs, n) -> mapUser(rs))
        .optional()
        .orElse(null);
  }

  @Override
  public AuthModels.SysUser findUserByMobileAndChannel(String mobile, ChannelType channel) {
    return jdbc.sql("""
            SELECT user_id, username, password_hash, channel, customer_code, mobile, enabled, last_face_verified_at
            FROM auth_sys_user
            WHERE mobile = :m AND channel = :c
            """)
        .param("m", mobile)
        .param("c", channel.name())
        .query((rs, n) -> mapUser(rs))
        .optional()
        .orElse(null);
  }

  @Override
  public AuthModels.SysUser findUserById(String userId) {
    return jdbc.sql("""
            SELECT user_id, username, password_hash, channel, customer_code, mobile, enabled, last_face_verified_at
            FROM auth_sys_user
            WHERE user_id = :uid
            """)
        .param("uid", userId)
        .query((rs, n) -> mapUser(rs))
        .optional()
        .orElse(null);
  }

  @Override
  public void saveUserAndPlanRoles(AuthModels.SysUser user, List<String> planCodes, String roleCode) {
    jdbc.sql("""
            INSERT INTO auth_sys_user
              (user_id, username, password_hash, channel, customer_code, mobile, enabled, last_face_verified_at)
            VALUES (:uid, :u, :pw, :ch, :cc, :mob, :en, :fv)
            ON DUPLICATE KEY UPDATE
              password_hash = VALUES(password_hash),
              customer_code = VALUES(customer_code),
              mobile = VALUES(mobile),
              enabled = VALUES(enabled)
            """)
        .param("uid", user.userId())
        .param("u", user.username())
        .param("pw", user.passwordHash())
        .param("ch", user.channel().name())
        .param("cc", user.customerCode())
        .param("mob", user.mobile())
        .param("en", user.enabled())
        .param("fv", user.lastFaceVerifiedAt() != null ? Timestamp.from(user.lastFaceVerifiedAt()) : null)
        .update();
    if (planCodes != null) {
      for (String pc : planCodes) {
        jdbc.sql("""
                INSERT IGNORE INTO auth_user_plan_role (user_id, plan_code, role_code)
                VALUES (:uid, :pc, :rc)
                """)
            .param("uid", user.userId())
            .param("pc", pc)
            .param("rc", roleCode)
            .update();
      }
    }
  }

  @Override
  public void updateUserEnabled(String userId, boolean enabled) {
    jdbc.sql("UPDATE auth_sys_user SET enabled = :en WHERE user_id = :uid")
        .param("en", enabled)
        .param("uid", userId)
        .update();
  }

  @Override
  public void updateUserFaceVerifiedAt(String userId, Instant verifiedAt) {
    jdbc.sql("UPDATE auth_sys_user SET last_face_verified_at = :ts WHERE user_id = :uid")
        .param("ts", Timestamp.from(verifiedAt))
        .param("uid", userId)
        .update();
  }

  @Override
  public AuthModels.CustomerChannelConfig findCustomerConfig(String customerCode) {
    return jdbc.sql("""
            SELECT customer_code, internet_enabled, branch_enabled, allowed_login_modes_json,
                   accepted_agreement_version, agreement_accepted_by, agreement_accepted_at
            FROM auth_customer_channel_config
            WHERE customer_code = :cc
            """)
        .param("cc", customerCode)
        .query((rs, n) -> {
          Timestamp ts = rs.getTimestamp("agreement_accepted_at");
          return new AuthModels.CustomerChannelConfig(
              rs.getString("customer_code"),
              rs.getBoolean("internet_enabled"),
              rs.getBoolean("branch_enabled"),
              fromJsonSet(rs.getString("allowed_login_modes_json")),
              rs.getString("accepted_agreement_version"),
              rs.getString("agreement_accepted_by"),
              ts != null ? ts.toInstant() : null);
        })
        .optional()
        .orElse(null);
  }

  @Override
  public void saveCustomerConfig(AuthModels.CustomerChannelConfig cfg) {
    jdbc.sql("""
            INSERT INTO auth_customer_channel_config
              (customer_code, internet_enabled, branch_enabled, allowed_login_modes_json,
               accepted_agreement_version, agreement_accepted_by, agreement_accepted_at)
            VALUES (:cc, :ie, :be, :modes, :av, :ab, :at)
            ON DUPLICATE KEY UPDATE
              internet_enabled = VALUES(internet_enabled),
              branch_enabled = VALUES(branch_enabled),
              allowed_login_modes_json = VALUES(allowed_login_modes_json)
            """)
        .param("cc", cfg.customerCode())
        .param("ie", cfg.internetEnabled())
        .param("be", cfg.branchEnabled())
        .param("modes", toJson(cfg.allowedLoginModes()))
        .param("av", cfg.acceptedAgreementVersion())
        .param("ab", cfg.agreementAcceptedBy())
        .param("at", cfg.agreementAcceptedAt() != null ? Timestamp.from(cfg.agreementAcceptedAt()) : null)
        .update();
  }

  @Override
  public void updateCustomerAgreement(String customerCode, String version, String userId, Instant acceptedAt) {
    jdbc.sql("""
            UPDATE auth_customer_channel_config
            SET accepted_agreement_version = :ver,
                agreement_accepted_by = :uid,
                agreement_accepted_at = :ts
            WHERE customer_code = :cc
            """)
        .param("ver", version)
        .param("uid", userId)
        .param("ts", Timestamp.from(acceptedAt))
        .param("cc", customerCode)
        .update();
  }

  @Override
  public void savePlan(AuthModels.PlanMetadata plan) {
    jdbc.sql("""
            INSERT INTO auth_plan_metadata (plan_code, plan_name, customer_code, product_code, operation_mode, account_manager_code)
            VALUES (:pc, :pn, :cc, :prd, :om, :am)
            ON DUPLICATE KEY UPDATE
              plan_name = VALUES(plan_name),
              customer_code = VALUES(customer_code),
              product_code = VALUES(product_code),
              operation_mode = VALUES(operation_mode),
              account_manager_code = VALUES(account_manager_code)
            """)
        .param("pc", plan.planCode())
        .param("pn", plan.planName())
        .param("cc", plan.customerCode())
        .param("prd", plan.productCode())
        .param("om", plan.operationMode())
        .param("am", plan.accountManagerCode())
        .update();
  }

  @Override
  public AuthModels.PlanMetadata findPlan(String planCode) {
    return jdbc.sql("""
            SELECT plan_code, plan_name, customer_code, product_code, operation_mode, account_manager_code
            FROM auth_plan_metadata WHERE plan_code = :pc
            """)
        .param("pc", planCode)
        .query((rs, n) -> mapPlan(rs))
        .optional()
        .orElse(null);
  }

  @Override
  public List<AuthModels.PlanMetadata> findAllPlans() {
    return jdbc.sql("SELECT plan_code, plan_name, customer_code, product_code, operation_mode, account_manager_code FROM auth_plan_metadata")
        .query((rs, n) -> mapPlan(rs))
        .list();
  }

  @Override
  public List<AuthModels.PlanMetadata> findDirectPlansForUser(String userId) {
    return jdbc.sql("""
            SELECT DISTINCT p.plan_code, p.plan_name, p.customer_code, p.product_code, p.operation_mode, p.account_manager_code
            FROM auth_user_plan_role upr
            JOIN auth_plan_metadata p ON upr.plan_code = p.plan_code
            WHERE upr.user_id = :uid
            """)
        .param("uid", userId)
        .query((rs, n) -> mapPlan(rs))
        .list();
  }

  @Override
  public List<AuthModels.SysMenu> findMenusByChannel(ChannelType channel) {
    return jdbc.sql("""
            SELECT menu_code, menu_name, path, channel, operation_mode, permission_code, plan_required
            FROM auth_sys_menu WHERE channel = :c
            """)
        .param("c", channel.name())
        .query((rs, n) -> new AuthModels.SysMenu(
            rs.getString("menu_code"),
            rs.getString("menu_name"),
            rs.getString("path"),
            ChannelType.valueOf(rs.getString("channel")),
            rs.getString("operation_mode"),
            rs.getString("permission_code"),
            rs.getBoolean("plan_required")))
        .list();
  }

  @Override
  public Set<String> findUserPermissionsOnPlan(String userId, String planCode) {
    List<String> perms = jdbc.sql("""
            SELECT DISTINCT rp.permission_code
            FROM auth_user_plan_role upr
            JOIN auth_role_permission rp ON upr.role_code = rp.role_code
            WHERE upr.user_id = :uid AND upr.plan_code = :pc
            """)
        .param("uid", userId)
        .param("pc", planCode)
        .query(String.class)
        .list();
    return new HashSet<>(perms);
  }

  @Override
  public Set<String> findUserRolesOnPlan(String userId, String planCode) {
    List<String> roles = jdbc.sql("""
            SELECT DISTINCT role_code FROM auth_user_plan_role
            WHERE user_id = :uid AND plan_code = :pc
            """)
        .param("uid", userId)
        .param("pc", planCode)
        .query(String.class)
        .list();
    return new HashSet<>(roles);
  }

  @Override
  public Set<String> findRolePermissions(String roleCode) {
    List<String> perms = jdbc.sql("SELECT permission_code FROM auth_role_permission WHERE role_code = :rc")
        .param("rc", roleCode)
        .query(String.class)
        .list();
    return new HashSet<>(perms);
  }

  @Override
  public void replaceUserRolesOnPlan(String userId, String planCode, Set<String> roleCodes) {
    jdbc.sql("DELETE FROM auth_user_plan_role WHERE user_id = :uid AND plan_code = :pc")
        .param("uid", userId)
        .param("pc", planCode)
        .update();
    if (roleCodes != null) {
      for (String rc : roleCodes) {
        jdbc.sql("INSERT IGNORE INTO auth_user_plan_role (user_id, plan_code, role_code) VALUES (:uid, :pc, :rc)")
            .param("uid", userId)
            .param("pc", planCode)
            .param("rc", rc)
            .update();
      }
    }
  }

  @Override
  public void replaceRolePermissions(String roleCode, Set<String> permissionCodes) {
    jdbc.sql("DELETE FROM auth_role_permission WHERE role_code = :rc")
        .param("rc", roleCode)
        .update();
    if (permissionCodes != null) {
      for (String perm : permissionCodes) {
        jdbc.sql("INSERT IGNORE INTO auth_role_permission (role_code, permission_code) VALUES (:rc, :pc)")
            .param("rc", roleCode)
            .param("pc", perm)
            .update();
      }
    }
  }

  @Override
  public List<AuthModels.PlanBizRule> findAllPlanBizRules() {
    return jdbc.sql("SELECT rule_id, match_dimension, match_value, allow_biz_types_json, deny_biz_types_json FROM auth_plan_biz_rule")
        .query((rs, n) -> new AuthModels.PlanBizRule(
            rs.getString("rule_id"),
            rs.getString("match_dimension"),
            rs.getString("match_value"),
            fromJsonSet(rs.getString("allow_biz_types_json")),
            fromJsonSet(rs.getString("deny_biz_types_json"))))
        .list();
  }

  @Override
  public void saveDelegation(AuthModels.BizDelegation d) {
    jdbc.sql("""
            INSERT INTO auth_biz_delegation
              (delegation_id, source_plan_code, target_type, target_id, biz_types_json, valid_from, valid_to)
            VALUES (:id, :src, :tt, :tid, :bt, :vf, :vt)
            """)
        .param("id", d.delegationId())
        .param("src", d.sourcePlanCode())
        .param("tt", d.targetType())
        .param("tid", d.targetId())
        .param("bt", toJson(d.bizTypes()))
        .param("vf", Timestamp.from(d.validFrom()))
        .param("vt", Timestamp.from(d.validTo()))
        .update();
  }

  @Override
  public List<AuthModels.BizDelegation> findActiveDelegationsForUser(String userId, String currentPlanCode, Instant now) {
    Timestamp ts = Timestamp.from(now);
    return jdbc.sql("""
            SELECT delegation_id, source_plan_code, target_type, target_id, biz_types_json, valid_from, valid_to
            FROM auth_biz_delegation
            WHERE valid_from <= :now AND valid_to >= :now
              AND ((target_type = 'USER' AND target_id = :uid)
                   OR (:curPlan IS NOT NULL AND target_type = 'PLAN' AND target_id = :curPlan))
            """)
        .param("now", ts)
        .param("uid", userId)
        .param("curPlan", currentPlanCode)
        .query((rs, n) -> new AuthModels.BizDelegation(
            rs.getString("delegation_id"),
            rs.getString("source_plan_code"),
            rs.getString("target_type"),
            rs.getString("target_id"),
            fromJsonSet(rs.getString("biz_types_json")),
            rs.getTimestamp("valid_from").toInstant(),
            rs.getTimestamp("valid_to").toInstant()))
        .list();
  }

  @Override
  public void saveLoginLog(AuthModels.LoginLogRecord r) {
    jdbc.sql("""
            INSERT INTO auth_login_log
              (login_trace_id, channel, login_mode, user_id, username_or_mobile, customer_code,
               step_trace, result_status, failure_reason, occurred_at)
            VALUES (:tid, :ch, :mode, :uid, :um, :cc, :st, :res, :err, :ts)
            """)
        .param("tid", r.loginTraceId())
        .param("ch", r.channel().name())
        .param("mode", r.loginMode())
        .param("uid", r.userId())
        .param("um", r.usernameOrMobile())
        .param("cc", r.customerCode())
        .param("st", r.stepTrace())
        .param("res", r.resultStatus())
        .param("err", r.failureReason())
        .param("ts", Timestamp.from(r.occurredAt()))
        .update();
  }

  @Override
  public List<AuthModels.LoginLogRecord> findRecentLoginLogs(int limit) {
    return jdbc.sql("""
            SELECT login_trace_id, channel, login_mode, user_id, username_or_mobile, customer_code,
                   step_trace, result_status, failure_reason, occurred_at
            FROM auth_login_log
            ORDER BY id DESC
            LIMIT :lim
            """)
        .param("lim", limit)
        .query((rs, n) -> new AuthModels.LoginLogRecord(
            rs.getString("login_trace_id"),
            ChannelType.valueOf(rs.getString("channel")),
            rs.getString("login_mode"),
            rs.getString("user_id"),
            rs.getString("username_or_mobile"),
            rs.getString("customer_code"),
            rs.getString("step_trace"),
            rs.getString("result_status"),
            rs.getString("failure_reason"),
            rs.getTimestamp("occurred_at").toInstant()))
        .list();
  }

  @Override
  public void saveChangeAudit(AuthModels.ChangeAuditRecord r) {
    jdbc.sql("""
            INSERT INTO auth_change_audit_log
              (audit_id, target_type, target_id, action, operator_id, before_json, after_json, remark, occurred_at)
            VALUES (:aid, :tt, :tid, :act, :op, :bj, :aj, :rmk, :ts)
            """)
        .param("aid", r.auditId())
        .param("tt", r.targetType())
        .param("tid", r.targetId())
        .param("act", r.action())
        .param("op", r.operatorId())
        .param("bj", r.beforeJson())
        .param("aj", r.afterJson())
        .param("rmk", r.remark())
        .param("ts", Timestamp.from(r.occurredAt()))
        .update();
  }

  @Override
  public List<AuthModels.ChangeAuditRecord> findRecentChangeAudits(String targetType, int limit) {
    String sql = (targetType != null && !targetType.isBlank())
        ? "SELECT audit_id, target_type, target_id, action, operator_id, before_json, after_json, remark, occurred_at FROM auth_change_audit_log WHERE target_type = :tt ORDER BY id DESC LIMIT :lim"
        : "SELECT audit_id, target_type, target_id, action, operator_id, before_json, after_json, remark, occurred_at FROM auth_change_audit_log ORDER BY id DESC LIMIT :lim";
    var spec = jdbc.sql(sql).param("lim", limit);
    if (targetType != null && !targetType.isBlank()) {
      spec = spec.param("tt", targetType);
    }
    return spec.query((rs, n) -> new AuthModels.ChangeAuditRecord(
            rs.getString("audit_id"),
            rs.getString("target_type"),
            rs.getString("target_id"),
            rs.getString("action"),
            rs.getString("operator_id"),
            rs.getString("before_json"),
            rs.getString("after_json"),
            rs.getString("remark"),
            rs.getTimestamp("occurred_at").toInstant()))
        .list();
  }

  private AuthModels.SysUser mapUser(ResultSet rs) throws SQLException {
    Timestamp fv = rs.getTimestamp("last_face_verified_at");
    return new AuthModels.SysUser(
        rs.getString("user_id"),
        rs.getString("username"),
        rs.getString("password_hash"),
        ChannelType.valueOf(rs.getString("channel")),
        rs.getString("customer_code"),
        rs.getString("mobile"),
        rs.getBoolean("enabled"),
        fv != null ? fv.toInstant() : null);
  }

  private AuthModels.PlanMetadata mapPlan(ResultSet rs) throws SQLException {
    return new AuthModels.PlanMetadata(
        rs.getString("plan_code"),
        rs.getString("plan_name"),
        rs.getString("customer_code"),
        rs.getString("product_code"),
        rs.getString("operation_mode"),
        rs.getString("account_manager_code"));
  }

  private String toJson(Object o) {
    try {
      return objectMapper.writeValueAsString(o);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Set<String> fromJsonSet(String json) {
    if (json == null || json.isBlank()) return Set.of();
    try {
      return objectMapper.readValue(json, new TypeReference<>() {
      });
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
