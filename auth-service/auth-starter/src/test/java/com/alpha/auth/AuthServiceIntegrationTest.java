package com.alpha.auth;

import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("三渠道权限隔离、运作模式菜单路由、二次登录互踢与业务代办集成测试（MockMvc + H2 + Redis）")
class AuthServiceIntegrationTest {

  @Autowired
  MockMvc mockMvc;
  @Autowired
  ObjectMapper objectMapper;
  @Autowired
  StpChannelManager channelManager;

  @Test
  void shouldIsolateThreeChannelsAndSwitchMenusByOperationMode() throws Exception {
    // 1. 互联网渠道登录
    MvcResult netRes = mockMvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"channel\":\"INTERNET\",\"username\":\"op1\",\"password\":\"123456\",\"smsCode\":\"123456\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isSuccess").value(true))
        .andReturn();
    JsonNode netData = readData(netRes);
    String netTokenName = netData.get("tokenName").asText();
    String netTokenVal = netData.get("tokenValue").asText();

    // 切换单受托计划 -> 返回 PAY_ST 菜单，且水平越权访问 PLAN-31-2 被拦截
    MvcResult stRes = mockMvc.perform(post("/api/v1/auth/switch-plan")
            .header("X-Channel", "INTERNET")
            .header(netTokenName, netTokenVal)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"planCode\":\"PLAN-ST-1\"}"))
        .andExpect(status().isOk())
        .andReturn();
    assertThat(menuCodes(readData(stRes))).containsExactly("PAY_ST");

    mockMvc.perform(get("/api/v1/auth/check-plan-scope")
            .param("planCode", "PLAN-ST-1")
            .header("X-Channel", "INTERNET")
            .header(netTokenName, netTokenVal))
        .andExpect(status().isOk());

    mockMvc.perform(get("/api/v1/auth/check-plan-scope")
            .param("planCode", "PLAN-31-2")
            .header("X-Channel", "INTERNET")
            .header(netTokenName, netTokenVal))
        .andExpect(jsonPath("$.isSuccess").value(false));

    // 切换 3+1 计划 -> 返回 PAY_31 菜单
    MvcResult m31Res = mockMvc.perform(post("/api/v1/auth/switch-plan")
            .header("X-Channel", "INTERNET")
            .header(netTokenName, netTokenVal)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"planCode\":\"PLAN-31-2\"}"))
        .andExpect(status().isOk())
        .andReturn();
    assertThat(menuCodes(readData(m31Res))).containsExactly("PAY_31");

    // 2. 网点渠道登录 + 二次登录（锁定单计划并踢掉互联网会话）
    MvcResult brRes = mockMvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"channel\":\"BRANCH\",\"username\":\"br1\",\"password\":\"123456\",\"smsCode\":\"123456\"}"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode brData = readData(brRes);
    String brTokenName = brData.get("tokenName").asText();
    String brTokenVal = brData.get("tokenValue").asText();

    mockMvc.perform(post("/api/v1/auth/branch/secondary-login")
            .header("X-Channel", "BRANCH")
            .header(brTokenName, brTokenVal)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"operatorUsername\":\"op1\",\"password\":\"123456\",\"smsCode\":\"123456\",\"targetPlanCode\":\"PLAN-ST-1\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.activePlanCode").value("PLAN-ST-1"));

    assertThat(channelManager.logic(ChannelType.INTERNET).getLoginIdByToken(netTokenVal)).isNull();

    // 3. 业务代办授权与校验
    String grantBody = objectMapper.writeValueAsString(new AuthDtos.GrantDelegationRequest(
        "PLAN-31-2", "USER", "u-op-1", Set.of("ANNUITY_PAY"),
        Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));
    mockMvc.perform(post("/api/v1/auth/delegations")
            .header("X-Channel", "HQ")
            .contentType(MediaType.APPLICATION_JSON)
            .content(grantBody))
        .andExpect(status().isOk());

    mockMvc.perform(get("/api/v1/internal/auth/delegations/check")
            .param("userId", "u-op-1")
            .param("sourcePlanCode", "PLAN-ST-1")
            .param("targetPlanCode", "PLAN-31-2")
            .param("bizType", "ANNUITY_PAY"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.allowed").value(true));

    mockMvc.perform(get("/api/v1/internal/auth/delegations/check")
            .param("userId", "u-op-1")
            .param("sourcePlanCode", "PLAN-ST-1")
            .param("targetPlanCode", "PLAN-31-2")
            .param("bizType", "ANNUITY_ENROLL"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.allowed").value(false));
  }

  @Test
  void shouldSupportEnterpriseUkeyMobileAndCheckpointsAndAuditLogs() throws Exception {
    // 1. 企业 UKEY + 经办人手机号登录（u-op-1 绑定 13800138000 与企业 000234）
    mockMvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"channel\":\"INTERNET\",\"loginMode\":\"ENTERPRISE_UKEY_MOBILE\",\"mobile\":\"13800138000\",\"ukeySignature\":\"ENT-UKEY:000234\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"))
        .andExpect(jsonPath("$.data.tokenValue").isNotEmpty());

    // 2. 新客户未签协议 -> 触发 SIGN_AGREEMENT 挂起 -> 签署后 resume 放行
    mockMvc.perform(post("/api/v1/auth/customers/open-channel")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerCode\":\"000999\",\"internetEnabled\":true,\"branchEnabled\":true,\"allowedLoginModes\":[\"SMS_PWD\"]}"))
        .andExpect(status().isOk());
    mockMvc.perform(post("/api/v1/auth/plans")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"planCode\":\"PLAN-999\",\"planName\":\"新客户计划\",\"customerCode\":\"000999\",\"productCode\":\"PROD-1\",\"operationMode\":\"SINGLE_TRUSTEE\",\"accountManagerCode\":\"ABC\"}"))
        .andExpect(status().isOk());
    mockMvc.perform(post("/api/v1/auth/operators")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"op999\",\"password\":\"123456\",\"customerCode\":\"000999\",\"mobile\":\"13900139999\",\"planCodes\":[\"PLAN-999\"],\"roleCode\":\"ROLE_OP\"}"))
        .andExpect(status().isOk());

    MvcResult chalRes = mockMvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"channel\":\"INTERNET\",\"username\":\"op999\",\"password\":\"123456\",\"smsCode\":\"123456\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CHALLENGE_REQUIRED"))
        .andExpect(jsonPath("$.data.challengeType").value("SIGN_AGREEMENT"))
        .andReturn();
    String preAuthToken = readData(chalRes).get("preAuthToken").asText();

    mockMvc.perform(post("/api/v1/auth/challenges/agreement/sign")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"preAuthToken\":\"" + preAuthToken + "\",\"agreementVersion\":\"v1.0\"}"))
        .andExpect(status().isOk());

    mockMvc.perform(post("/api/v1/auth/login/resume")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"preAuthToken\":\"" + preAuthToken + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"))
        .andExpect(jsonPath("$.data.activePlanCode").value("PLAN-999"));

    // 3. 验证登录流水与变更流水均已落库可查
    mockMvc.perform(get("/api/v1/auth/audit/logins").param("limit", "10"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").isArray());
    mockMvc.perform(get("/api/v1/auth/audit/changes").param("limit", "10"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").isArray());
  }

  private JsonNode readData(MvcResult res) throws Exception {
    return objectMapper.readTree(res.getResponse().getContentAsString()).get("data");
  }

  private List<String> menuCodes(JsonNode data) {
    List<String> codes = new ArrayList<>();
    data.get("menus").forEach(m -> codes.add(m.get("menuCode").asText()));
    return codes;
  }
}
