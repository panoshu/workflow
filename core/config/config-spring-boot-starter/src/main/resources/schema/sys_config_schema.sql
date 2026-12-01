CREATE TABLE IF NOT EXISTS sys_config_item (
  config_key   VARCHAR(128) NOT NULL PRIMARY KEY,
  config_value TEXT         NOT NULL,
  description  VARCHAR(256) NULL,
  updated_at   TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
);

CREATE TABLE IF NOT EXISTS sys_dict_item (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  dict_type  VARCHAR(64)  NOT NULL,
  item_code  VARCHAR(64)  NOT NULL,
  item_label VARCHAR(128) NOT NULL,
  sort_order INT          NOT NULL DEFAULT 0,
  enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_dict_type_code (dict_type, item_code)
);

INSERT IGNORE INTO sys_config_item (config_key, config_value, description) VALUES
  ('feature.annuity.multi-plan-split.enabled', 'true', '是否开启表单按计划自动拆单'),
  ('feature.annuity.approval.enabled', 'true', '是否开启提交前多级审批'),
  ('annuity.form.max-size-mb', '20', '表单上传最大限制(MB)'),
  ('annuity.ui.rules.DEFAULT.MATERIALS_PENDING',
   '[{"customerCode":"*","productCode":"*","planCode":"*","operationMode":"*","accountManagerCode":"*","title":"{{bizType}} · 证明材料补充","tips":"计划 {{planCode}}（{{operationMode}}）当前处于材料上传阶段，请上传加盖公章的证明附件。","submitLabel":"提交证明材料","fields":{"materialFileIds":{"visible":true,"required":true,"label":"证明材料附件"},"accountManagerRemark":{"visible":false,"required":false,"label":"账管人复核意见"}}},{"operationMode":"TRUSTEE_AND_ACCOUNT_MANAGER","tips":"【3+1模式提示】计划 {{planCode}} 需由账管人 {{accountManagerCode}} 协同复核后提交。","fields":{"accountManagerRemark":{"visible":true,"required":true,"label":"3+1 账管人复核意见"}}},{"accountManagerCode":"ABC","tips":"【农行账管专属】计划 {{planCode}} 请同步上传农行回执联（ABC_REPORT）。"}]',
   '材料上传步骤多维度UI字段与动态文案配置'),
  ('annuity.ui.rules.DEFAULT.CONFIRM_REQUIRED',
   '[{"customerCode":"*","title":"{{bizType}} · 外部校验结果确认","tips":"计划 {{planCode}} 已完成外部预校验，请核对无误后推进下一步。","submitLabel":"确认并继续"},{"operationMode":"SINGLE_TRUSTEE","tips":"【单受托提示】计划 {{planCode}} 由受托人单方确认即可流转。"}]',
   '校验确认步骤多维度UI字段与动态文案配置');

INSERT IGNORE INTO sys_dict_item (dict_type, item_code, item_label, sort_order, enabled) VALUES
  ('OPERATION_MODE', 'SINGLE_TRUSTEE', '单受托模式', 1, TRUE),
  ('OPERATION_MODE', 'TRUSTEE_AND_ACCOUNT_MANAGER', '受托+账管(3+1)模式', 2, TRUE),
  ('BIZ_TYPE', 'ANNUITY_ENROLL', '员工加入企业计划', 1, TRUE),
  ('BIZ_TYPE', 'ANNUITY_PAY', '员工账户支付', 2, TRUE),
  ('BIZ_TYPE', 'ANNUITY_TRANSFER', '企业计划间转移', 3, TRUE);
