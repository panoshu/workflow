package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
        SELECT user_id, username, password_hash, channel, customer_code, enabled
        FROM auth_sys_user
        WHERE username = :u AND channel = :c
        """)
        .param("u", username)
        .param("c", channel.name())
        .query((rs, n) -> new AuthModels.SysUser(
            rs.getString("user_id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            ChannelType.valueOf(rs.getString("channel")),
            rs.getString("customer_code"),
            rs.getBoolean("enabled")))
        .optional()
        .orElse(null);
  }

  @Override
  public AuthModels.CustomerChannelConfig findCustomerConfig(String customerCode) {
    return jdbc.sql("""
        SELECT customer_code, internet_enabled, branch_enabled, allowed_login_modes_json
        FROM auth_customer_channel_config
        WHERE customer_code = :cc
        """)
        .param("cc", customerCode)
        .query((rs, n) -> new AuthModels.CustomerChannelConfig(
            rs.getString("customer_code"),
            rs.getBoolean("internet_enabled"),
            rs.getBoolean("branch_enabled"),
            fromJsonSet(rs.getString("allowed_login_modes_json"))))
        .optional()
        .orElse(null);
  }

  @Override
  public void saveCustomerConfig(AuthModels.CustomerChannelConfig cfg) {
    jdbc.sql("""
        INSERT INTO auth_customer_channel_config
          (customer_code, internet_enabled, branch_enabled, allowed_login_modes_json)
        VALUES (:cc, :ie, :be, :modes)
        ON DUPLICATE KEY UPDATE
          internet_enabled = VALUES(internet_enabled),
          branch_enabled = VALUES(branch_enabled),
          allowed_login_modes_json = VALUES(allowed_login_modes_json)
        """)
        .param("cc", cfg.customerCode())
        .param("ie", cfg.internetEnabled())
        .param("be", cfg.branchEnabled())
        .param("modes", toJson(cfg.allowedLoginModes()))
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

  private AuthModels.PlanMetadata mapPlan(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new AuthModels.PlanMetadata(
        rs.getString("plan_code"),
        rs.getString("plan_name"),
        rs.getString("customer_code"),
        rs.getString("product_code"),
        rs.getString("operation_mode"),
        rs.getString("account_manager_code"));
  }

  private String toJson(Object o) {
    try { return objectMapper.writeValueAsString(o); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }

  private Set<String> fromJsonSet(String json) {
    if (json == null || json.isBlank()) return Set.of();
    try { return objectMapper.readValue(json, new TypeReference<>() {}); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }
}
