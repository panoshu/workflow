-- MySQL 8.0.16+
-- One row per physical sequence key. `step` is immutable during normal allocation.
CREATE TABLE `t_id_generator`
(
    `seq_key`     VARCHAR(64)
                  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin
                  NOT NULL COMMENT '物理序列键，唯一标识一个独立序列',
    `max_id`      BIGINT   NOT NULL DEFAULT 0 COMMENT '已分配号段的最大序号',
    `step`        INT      NOT NULL COMMENT '该物理序列固定的号段步长，首次创建时确定',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
    PRIMARY KEY (`seq_key`),
    CONSTRAINT `chk_id_generator_step` CHECK (`step` > 0),
    CONSTRAINT `chk_id_generator_max_id` CHECK (`max_id` >= 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_bin
  COMMENT='ID号段生成器';
