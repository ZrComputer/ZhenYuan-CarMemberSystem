-- CarMemberSystem V1.1.1 完整数据库结构
-- 适用于全新的空 MySQL 8.4 数据库。请先选择目标数据库后再执行。
-- 本文件不依赖 Flyway，不创建或维护 flyway_schema_history。
-- 金额统一使用整数“分”；业务时间统一使用 Unix 毫秒时间戳，日期字段除外。

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ============================================================================
-- 1. accounts：系统账号表，统一保存会员、员工和管理员账号
-- ============================================================================
CREATE TABLE `accounts` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '账号唯一编号',
  `openId` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '微信 OpenID；后台账号使用内部占位值',
  `name` varchar(24) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `roleName` varchar(12) COLLATE utf8mb4_bin NOT NULL COMMENT '账号角色：member、staff 或 admin',
  PRIMARY KEY (`id`),
  UNIQUE KEY `openId` (`openId`),
  CONSTRAINT `accounts_chk_1` CHECK ((`roleName` in (_utf8mb4'member',_utf8mb4'staff',_utf8mb4'admin')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='系统账号表，统一保存会员、员工和管理员账号';

-- ============================================================================
-- 2. campaigns：营销活动配置表
-- ============================================================================
CREATE TABLE `campaigns` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `kind` varchar(20) COLLATE utf8mb4_bin NOT NULL COMMENT '业务类型',
  `reward_points` int NOT NULL COMMENT '活动奖励积分数量',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='营销活动配置表';

-- ============================================================================
-- 3. commission_rules：销售分佣比例规则表
-- ============================================================================
CREATE TABLE `commission_rules` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `percent_value` int NOT NULL COMMENT '分佣百分比整数值',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售分佣比例规则表';

-- ============================================================================
-- 4. content_items：后台发布的内容信息表
-- ============================================================================
CREATE TABLE `content_items` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `kind` varchar(20) COLLATE utf8mb4_bin NOT NULL COMMENT '业务类型',
  `title` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '标题',
  `body_text` varchar(1800) COLLATE utf8mb4_bin NOT NULL COMMENT '正文内容',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='后台发布的内容信息表';

-- ============================================================================
-- 5. coupon_groups：卡券业务分组表
-- ============================================================================
CREATE TABLE `coupon_groups` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='卡券业务分组表';

-- ============================================================================
-- 6. goods_categories：商品分类表
-- ============================================================================
CREATE TABLE `goods_categories` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='商品分类表';

-- ============================================================================
-- 7. grades：会员等级与权益配置表
-- ============================================================================
CREATE TABLE `grades` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员等级唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `discount_percent` int NOT NULL COMMENT '折扣百分比整数值',
  `points_factor` int NOT NULL COMMENT '会员等级积分倍率',
  `price_fen` int NOT NULL COMMENT '购买或升级该等级的价格，单位：分',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员等级与权益配置表';

-- ============================================================================
-- 8. issue_batches：电子卡券批量发放记录表
-- ============================================================================
CREATE TABLE `issue_batches` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='电子卡券批量发放记录表';

-- ============================================================================
-- 9. module_switch：后台模块全局启停配置表
-- ============================================================================
CREATE TABLE `module_switch` (
  `module_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '后台模块编号',
  `enabled` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`module_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='后台模块全局启停配置表';

-- ============================================================================
-- 10. notify_templates：外部消息渠道模板配置表
-- ============================================================================
CREATE TABLE `notify_templates` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `channel` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '消息或业务渠道',
  `scene` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '消息模板适用场景',
  `template_key` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '外部渠道模板标识',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='外部消息渠道模板配置表';

-- ============================================================================
-- 11. recharge_plans：会员余额充值方案表
-- ============================================================================
CREATE TABLE `recharge_plans` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `amount_fen` int NOT NULL COMMENT '金额，单位：分',
  `bonus_fen` int NOT NULL COMMENT '赠送金额，单位：分',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员余额充值方案表';

-- ============================================================================
-- 12. service_categories：汽车服务分类表
-- ============================================================================
CREATE TABLE `service_categories` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务分类唯一编号',
  `name` varchar(12) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`),
  UNIQUE KEY `name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='汽车服务分类表';

-- ============================================================================
-- 13. services：汽车服务项目及价格表
-- ============================================================================
CREATE TABLE `services` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目唯一编号',
  `name` varchar(24) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `category` varchar(12) COLLATE utf8mb4_bin NOT NULL COMMENT '服务分类名称',
  `minutes` int NOT NULL COMMENT '预计服务时长，单位：分钟',
  `priceFen` int NOT NULL COMMENT '服务价格，单位：分',
  `active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`),
  KEY `idx_services_active_category` (`active`,`category`,`name`),
  CONSTRAINT `chk_services_active` CHECK ((`active` in (0,1))),
  CONSTRAINT `chk_services_category` CHECK ((char_length(trim(`category`)) between 1 and 12)),
  CONSTRAINT `chk_services_minutes` CHECK ((`minutes` between 1 and 600)),
  CONSTRAINT `chk_services_name` CHECK ((char_length(trim(`name`)) between 1 and 24)),
  CONSTRAINT `chk_services_price` CHECK ((`priceFen` between 0 and 9999999))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='汽车服务项目及价格表';

-- ============================================================================
-- 14. shoplock：全店关键写操作的数据库互斥锁表
-- ============================================================================
CREATE TABLE `shoplock` (
  `id` int NOT NULL COMMENT '固定锁记录编号，当前使用 1',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='全店关键写操作的数据库互斥锁表';

-- ============================================================================
-- 15. stores：门店基础信息表
-- ============================================================================
CREATE TABLE `stores` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '门店唯一编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `address` varchar(200) COLLATE utf8mb4_bin NOT NULL COMMENT '完整地址文本',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='门店基础信息表';

-- ============================================================================
-- 16. action_log：业务操作幂等日志，防止相同请求重复执行
-- ============================================================================
CREATE TABLE `action_log` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `request_key` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '调用方提供的幂等请求编号',
  `action_name` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '操作类型名称',
  `input_hash` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '请求参数摘要，用于幂等冲突检测',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  UNIQUE KEY `actor_id` (`actor_id`,`request_key`),
  CONSTRAINT `action_log_ibfk_1` FOREIGN KEY (`actor_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='业务操作幂等日志，防止相同请求重复执行';

-- ============================================================================
-- 17. addresses：会员收货地址表
-- ============================================================================
CREATE TABLE `addresses` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `recipient` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '收货人姓名',
  `mobile` varchar(20) COLLATE utf8mb4_bin NOT NULL COMMENT '手机号码',
  `address` varchar(200) COLLATE utf8mb4_bin NOT NULL COMMENT '完整地址文本',
  PRIMARY KEY (`id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `addresses_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员收货地址表';

-- ============================================================================
-- 18. campaign_log：会员参与营销活动的记录表
-- ============================================================================
CREATE TABLE `campaign_log` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `campaign_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '营销活动编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `event_key` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '业务事件幂等标识',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  UNIQUE KEY `campaign_id` (`campaign_id`,`member_id`,`event_key`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `campaign_log_ibfk_1` FOREIGN KEY (`campaign_id`) REFERENCES `campaigns` (`id`),
  CONSTRAINT `campaign_log_ibfk_2` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员参与营销活动的记录表';

-- ============================================================================
-- 19. cards：会员服务次卡及使用次数表
-- ============================================================================
CREATE TABLE `cards` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `memberId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `serviceId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目编号',
  `serviceName` varchar(24) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目名称快照',
  `total` int NOT NULL COMMENT '次卡总次数',
  `used` int NOT NULL DEFAULT '0' COMMENT '次卡已使用次数',
  `issuedBy` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '发卡操作人员账号编号',
  `createdAt` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `idx_cards_member` (`memberId`),
  KEY `idx_cards_service` (`serviceId`),
  KEY `fk_cards_issuer` (`issuedBy`),
  CONSTRAINT `fk_cards_issuer` FOREIGN KEY (`issuedBy`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_cards_member` FOREIGN KEY (`memberId`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_cards_service` FOREIGN KEY (`serviceId`) REFERENCES `services` (`id`),
  CONSTRAINT `chk_cards_total` CHECK ((`total` between 1 and 100)),
  CONSTRAINT `chk_cards_used` CHECK ((`used` between 0 and `total`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员服务次卡及使用次数表';

-- ============================================================================
-- 20. checkins：会员每日签到记录表
-- ============================================================================
CREATE TABLE `checkins` (
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `day_key` char(10) COLLATE utf8mb4_bin NOT NULL COMMENT '签到日期，格式：yyyy-MM-dd',
  PRIMARY KEY (`member_id`,`day_key`),
  CONSTRAINT `checkins_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员每日签到记录表';

-- ============================================================================
-- 21. coupon_types：卡券类型与发放规则表
-- ============================================================================
CREATE TABLE `coupon_types` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `group_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '所属分组编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `kind` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务类型',
  `amount` int NOT NULL COMMENT '卡券面值或次数，具体含义由 kind 决定',
  `cost_points` int NOT NULL COMMENT '兑换所需积分数量',
  `price_fen` int NOT NULL COMMENT '单价或价格，单位：分',
  `valid_days` int NOT NULL COMMENT '卡券有效天数',
  `stock` int NOT NULL COMMENT '当前库存数量',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`),
  KEY `group_id` (`group_id`),
  CONSTRAINT `coupon_types_ibfk_1` FOREIGN KEY (`group_id`) REFERENCES `coupon_groups` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='卡券类型与发放规则表';

-- ============================================================================
-- 22. delivery_jobs：短信、微信等外部消息投递任务表
-- ============================================================================
CREATE TABLE `delivery_jobs` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `channel` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '消息或业务渠道',
  `destination` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '消息接收地址或接收人标识',
  `template_key` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '外部渠道模板标识',
  `body_text` varchar(1000) COLLATE utf8mb4_bin NOT NULL COMMENT '正文内容',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  `attempts` int NOT NULL COMMENT '已经尝试投递的次数',
  `next_at` bigint NOT NULL COMMENT '下次投递时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `member_id` (`member_id`),
  KEY `idx_delivery_jobs_due` (`state`,`next_at`),
  CONSTRAINT `delivery_jobs_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='短信、微信等外部消息投递任务表';

-- ============================================================================
-- 23. goods：可销售商品信息表
-- ============================================================================
CREATE TABLE `goods` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `category_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '分类编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `price_fen` int NOT NULL COMMENT '单价或价格，单位：分',
  `stock` int NOT NULL COMMENT '当前库存数量',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`),
  KEY `category_id` (`category_id`),
  CONSTRAINT `goods_ibfk_1` FOREIGN KEY (`category_id`) REFERENCES `goods_categories` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='可销售商品信息表';

-- ============================================================================
-- 24. idempotency_requests：接口幂等请求及响应缓存表
-- ============================================================================
CREATE TABLE `idempotency_requests` (
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `operation` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '幂等保护的操作名称',
  `request_key` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '调用方提供的幂等请求编号',
  `input_hash` char(64) COLLATE utf8mb4_bin NOT NULL COMMENT '请求参数摘要，用于幂等冲突检测',
  `response_json` text COLLATE utf8mb4_bin NOT NULL COMMENT '首次成功请求的 JSON 响应快照',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`actor_id`,`operation`,`request_key`),
  CONSTRAINT `fk_idempotency_actor` FOREIGN KEY (`actor_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='接口幂等请求及响应缓存表';

-- ============================================================================
-- 25. ledger：会员余额和积分等资产变动流水表
-- ============================================================================
CREATE TABLE `ledger` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `asset` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '资产类型，例如 balance 或 points',
  `delta` bigint NOT NULL COMMENT '资产变动量，正数增加、负数扣减，单位由 asset 决定',
  `reason` varchar(160) COLLATE utf8mb4_bin NOT NULL COMMENT '资产变动原因',
  `ref_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '关联业务记录编号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `idx_ledger_member_asset` (`member_id`,`asset`,`created_at`),
  CONSTRAINT `ledger_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员余额和积分等资产变动流水表';

-- ============================================================================
-- 26. member_claims：会员账号认领临时码表
-- ============================================================================
CREATE TABLE `member_claims` (
  `code_hash` char(64) COLLATE utf8mb4_bin NOT NULL COMMENT '认领码的 SHA-256 摘要',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `expires_at` bigint NOT NULL COMMENT '失效时间，Unix 毫秒时间戳',
  PRIMARY KEY (`code_hash`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `member_claims_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员账号认领临时码表';

-- ============================================================================
-- 27. member_details：会员手机号、等级和启用状态等扩展资料表
-- ============================================================================
CREATE TABLE `member_details` (
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `mobile` varchar(20) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '手机号码',
  `enabled` int NOT NULL DEFAULT '1' COMMENT '是否启用：1 启用，0 停用',
  `version` bigint NOT NULL DEFAULT '0' COMMENT '乐观锁版本号',
  `grade_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '会员等级编号',
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_member_details_mobile` (`mobile`),
  CONSTRAINT `fk_member_details_account` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `chk_member_details_enabled` CHECK ((`enabled` in (0,1))),
  CONSTRAINT `chk_member_details_mobile` CHECK (regexp_like(`mobile`,_utf8mb4'^1[0-9]{10}$')),
  CONSTRAINT `chk_member_details_version` CHECK ((`version` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员手机号、等级和启用状态等扩展资料表';

-- ============================================================================
-- 28. messages：会员站内消息表
-- ============================================================================
CREATE TABLE `messages` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `title` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '标题',
  `body_text` varchar(1000) COLLATE utf8mb4_bin NOT NULL COMMENT '正文内容',
  `is_read` int NOT NULL COMMENT '是否已读：1 已读，0 未读',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `idx_messages_member_created` (`member_id`,`created_at`),
  CONSTRAINT `messages_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员站内消息表';

-- ============================================================================
-- 29. module_grants：后台账号的模块级授权表
-- ============================================================================
CREATE TABLE `module_grants` (
  `account_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '账号唯一编号',
  `module_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '后台模块编号',
  `enabled` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`account_id`,`module_id`),
  CONSTRAINT `module_grants_ibfk_1` FOREIGN KEY (`account_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='后台账号的模块级授权表';

-- ============================================================================
-- 30. notify_consents：会员消息通知授权记录表
-- ============================================================================
CREATE TABLE `notify_consents` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `template_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '消息模板编号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `member_id` (`member_id`),
  KEY `template_id` (`template_id`),
  CONSTRAINT `notify_consents_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `notify_consents_ibfk_2` FOREIGN KEY (`template_id`) REFERENCES `notify_templates` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员消息通知授权记录表';

-- ============================================================================
-- 31. referrals：会员邀请和推荐关系表
-- ============================================================================
CREATE TABLE `referrals` (
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `referrer_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '推荐人会员账号编号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`member_id`),
  KEY `referrer_id` (`referrer_id`),
  CONSTRAINT `referrals_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `referrals_ibfk_2` FOREIGN KEY (`referrer_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员邀请和推荐关系表';

-- ============================================================================
-- 32. sales：商品及服务销售订单主表
-- ============================================================================
CREATE TABLE `sales` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `store_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '门店编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  `total_fen` bigint NOT NULL COMMENT '订单总金额，单位：分',
  `paid_fen` bigint NOT NULL DEFAULT '0' COMMENT '实际支付金额，单位：分',
  `tender` varchar(20) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '支付方式，例如 cash、wallet、wechat、alipay 或 wx-mini',
  `shipping_address` varchar(300) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '下单时的收货地址快照',
  `voucher_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '卡券编号，可为空',
  `voucher_used` int NOT NULL DEFAULT '0' COMMENT '本次结算使用的卡券面值或次数',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `store_id` (`store_id`),
  KEY `idx_sales_member_created` (`member_id`,`created_at`),
  CONSTRAINT `sales_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `sales_ibfk_2` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='商品及服务销售订单主表';

-- ============================================================================
-- 33. security_audit：登录、改密等安全敏感操作审计表
-- ============================================================================
CREATE TABLE `security_audit` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '执行操作的账号编号',
  `action_name` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '操作类型名称',
  `target_id` varchar(80) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '安全事件涉及的目标记录编号',
  `detail` varchar(500) COLLATE utf8mb4_bin NOT NULL COMMENT '审计事件补充说明',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `idx_security_audit_created` (`created_at`),
  KEY `actor_id` (`actor_id`),
  CONSTRAINT `security_audit_ibfk_1` FOREIGN KEY (`actor_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='登录、改密等安全敏感操作审计表';

-- ============================================================================
-- 34. sessions：账号登录会话表，仅保存令牌摘要
-- ============================================================================
CREATE TABLE `sessions` (
  `tokenHash` char(64) COLLATE utf8mb4_bin NOT NULL COMMENT '会话令牌的 SHA-256 摘要',
  `accountId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '账号唯一编号',
  `expiresAt` bigint NOT NULL COMMENT '失效时间，Unix 毫秒时间戳',
  PRIMARY KEY (`tokenHash`),
  KEY `accountId` (`accountId`),
  CONSTRAINT `sessions_ibfk_1` FOREIGN KEY (`accountId`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='账号登录会话表，仅保存令牌摘要';

-- ============================================================================
-- 35. show_codes：会员或卡券临时核验码表
-- ============================================================================
CREATE TABLE `show_codes` (
  `secret_hash` char(64) COLLATE utf8mb4_bin NOT NULL COMMENT '核验码的 SHA-256 摘要',
  `owner_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '核验码所属账号编号',
  `voucher_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '卡券编号，可为空',
  `expires_at` bigint NOT NULL COMMENT '失效时间，Unix 毫秒时间戳',
  PRIMARY KEY (`secret_hash`),
  KEY `owner_id` (`owner_id`),
  CONSTRAINT `show_codes_ibfk_1` FOREIGN KEY (`owner_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员或卡券临时核验码表';

-- ============================================================================
-- 36. vehicles：会员车辆基础信息表
-- ============================================================================
CREATE TABLE `vehicles` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆唯一编号',
  `memberId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `plate` varchar(8) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆牌照号码',
  `model` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆型号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vehicles_plate` (`plate`),
  KEY `idx_vehicles_member` (`memberId`),
  CONSTRAINT `fk_vehicles_member` FOREIGN KEY (`memberId`) REFERENCES `accounts` (`id`),
  CONSTRAINT `chk_vehicles_model_length` CHECK ((char_length(trim(`model`)) between 1 and 32)),
  CONSTRAINT `chk_vehicles_plate_length` CHECK ((char_length(trim(`plate`)) between 7 and 8))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员车辆基础信息表';

-- ============================================================================
-- 37. web_login：后台网页登录凭据和锁定状态表
-- ============================================================================
CREATE TABLE `web_login` (
  `account_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '账号唯一编号',
  `login_name` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '后台登录名',
  `password_digest` varchar(180) COLLATE utf8mb4_bin NOT NULL COMMENT '使用安全算法生成的密码摘要',
  `failures` int NOT NULL DEFAULT '0' COMMENT '连续登录失败次数',
  `locked_until` bigint NOT NULL DEFAULT '0' COMMENT '登录锁定截止时间，Unix 毫秒时间戳',
  `enabled` int NOT NULL DEFAULT '1' COMMENT '是否启用：1 启用，0 停用',
  `must_change_password` int NOT NULL DEFAULT '0' COMMENT '是否必须修改初始密码：1 是，0 否',
  `version` bigint NOT NULL DEFAULT '0' COMMENT '乐观锁版本号',
  `password_changed_at` bigint NOT NULL DEFAULT '0' COMMENT '最近改密时间，Unix 毫秒时间戳',
  PRIMARY KEY (`account_id`),
  UNIQUE KEY `login_name` (`login_name`),
  CONSTRAINT `web_login_ibfk_1` FOREIGN KEY (`account_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='后台网页登录凭据和锁定状态表';

-- ============================================================================
-- 38. wx_recharges：微信充值订单及支付状态表
-- ============================================================================
CREATE TABLE `wx_recharges` (
  `id` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `amount_fen` int NOT NULL COMMENT '金额，单位：分',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  `transaction_id` varchar(64) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '微信支付交易号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  UNIQUE KEY `transaction_id` (`transaction_id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `wx_recharges_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='微信充值订单及支付状态表';

-- ============================================================================
-- 39. counter_payments：柜台聚合收单渠道记录表
-- ============================================================================
CREATE TABLE `counter_payments` (
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `channel_name` varchar(20) COLLATE utf8mb4_bin NOT NULL COMMENT '支付渠道名称',
  `channel_ref` varchar(100) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '外部支付渠道交易编号',
  PRIMARY KEY (`sale_id`),
  UNIQUE KEY `channel_ref` (`channel_ref`),
  CONSTRAINT `counter_payments_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='柜台聚合收单渠道记录表';

-- ============================================================================
-- 40. earnings：销售产生的积分和分佣记录表
-- ============================================================================
CREATE TABLE `earnings` (
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `points` bigint NOT NULL COMMENT '奖励积分数量',
  `commission_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '采用的分佣规则编号',
  `fee` bigint NOT NULL COMMENT '分佣金额，单位：分',
  PRIMARY KEY (`sale_id`),
  CONSTRAINT `earnings_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售产生的积分和分佣记录表';

-- ============================================================================
-- 41. invoices：销售订单开票申请表
-- ============================================================================
CREATE TABLE `invoices` (
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `title` varchar(100) COLLATE utf8mb4_bin NOT NULL COMMENT '标题',
  `tax_id` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '纳税人识别号',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  `invoice_no` varchar(80) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '开具成功后的发票号码',
  PRIMARY KEY (`sale_id`),
  CONSTRAINT `invoices_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售订单开票申请表';

-- ============================================================================
-- 42. maintenance：车辆保养提醒计划表
-- ============================================================================
CREATE TABLE `maintenance` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `vehicle_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆编号',
  `due_date` char(10) COLLATE utf8mb4_bin NOT NULL COMMENT '计划到期日期，格式：yyyy-MM-dd',
  `note` varchar(160) COLLATE utf8mb4_bin NOT NULL COMMENT '业务备注',
  `delivered` int NOT NULL COMMENT '是否已经投递提醒：1 是，0 否',
  PRIMARY KEY (`id`),
  KEY `vehicle_id` (`vehicle_id`),
  CONSTRAINT `maintenance_ibfk_1` FOREIGN KEY (`vehicle_id`) REFERENCES `vehicles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='车辆保养提醒计划表';

-- ============================================================================
-- 43. payment_refunds：销售订单支付退款记录表
-- ============================================================================
CREATE TABLE `payment_refunds` (
  `id` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `trade_no` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '微信支付商户订单号',
  `amount_fen` bigint NOT NULL COMMENT '申请退款金额，单位：分',
  `state` varchar(24) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  `provider_refund_id` varchar(80) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '外部支付渠道退款编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  `updated_at` bigint NOT NULL COMMENT '最后更新时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  UNIQUE KEY `sale_id` (`sale_id`),
  KEY `actor_id` (`actor_id`),
  CONSTRAINT `payment_refunds_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`),
  CONSTRAINT `payment_refunds_ibfk_2` FOREIGN KEY (`actor_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售订单支付退款记录表';

-- ============================================================================
-- 44. physical_batches：实体卡制卡批次表
-- ============================================================================
CREATE TABLE `physical_batches` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `request_key` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '调用方提供的幂等请求编号',
  `type_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '卡券类型编号',
  `quantity` int NOT NULL COMMENT '数量',
  `seed_key` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '实体卡批次随机种子标识',
  `created_at` bigint NOT NULL DEFAULT '0' COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  UNIQUE KEY `actor_id` (`actor_id`,`request_key`),
  KEY `type_id` (`type_id`),
  CONSTRAINT `physical_batches_ibfk_1` FOREIGN KEY (`type_id`) REFERENCES `coupon_types` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='实体卡制卡批次表';

-- ============================================================================
-- 45. physical_cards：实体卡密及领取状态表
-- ============================================================================
CREATE TABLE `physical_cards` (
  `code_hash` char(64) COLLATE utf8mb4_bin NOT NULL COMMENT '认领码的 SHA-256 摘要',
  `batch_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '所属批次编号',
  `type_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '卡券类型编号',
  `claimed_by` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '领取实体卡的会员账号编号',
  `voucher_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '卡券编号，可为空',
  PRIMARY KEY (`code_hash`),
  KEY `type_id` (`type_id`),
  CONSTRAINT `physical_cards_ibfk_1` FOREIGN KEY (`type_id`) REFERENCES `coupon_types` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='实体卡密及领取状态表';

-- ============================================================================
-- 46. recharge_bonus：微信充值订单关联的赠送金额表
-- ============================================================================
CREATE TABLE `recharge_bonus` (
  `trade_no` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '微信支付商户订单号',
  `plan_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '充值方案编号',
  `amount_fen` int NOT NULL COMMENT '本次充值赠送金额，单位：分',
  PRIMARY KEY (`trade_no`),
  CONSTRAINT `recharge_bonus_ibfk_1` FOREIGN KEY (`trade_no`) REFERENCES `wx_recharges` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='微信充值订单关联的赠送金额表';

-- ============================================================================
-- 47. reviews：会员商品评价表
-- ============================================================================
CREATE TABLE `reviews` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `goods_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '商品编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `stars` int NOT NULL COMMENT '评价星级',
  `body_text` varchar(500) COLLATE utf8mb4_bin NOT NULL COMMENT '正文内容',
  `active` int NOT NULL COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`id`),
  UNIQUE KEY `sale_id` (`sale_id`,`goods_id`),
  KEY `goods_id` (`goods_id`),
  CONSTRAINT `reviews_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`),
  CONSTRAINT `reviews_ibfk_2` FOREIGN KEY (`goods_id`) REFERENCES `goods` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员商品评价表';

-- ============================================================================
-- 48. sale_lines：销售订单商品明细表
-- ============================================================================
CREATE TABLE `sale_lines` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `goods_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '商品编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `price_fen` int NOT NULL COMMENT '单价或价格，单位：分',
  `quantity` int NOT NULL COMMENT '数量',
  PRIMARY KEY (`id`),
  KEY `sale_id` (`sale_id`),
  KEY `goods_id` (`goods_id`),
  CONSTRAINT `sale_lines_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`),
  CONSTRAINT `sale_lines_ibfk_2` FOREIGN KEY (`goods_id`) REFERENCES `goods` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售订单商品明细表';

-- ============================================================================
-- 49. service_goods：服务项目与商品的绑定关系表
-- ============================================================================
CREATE TABLE `service_goods` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `service_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目编号',
  `goods_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '商品编号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `service_id` (`service_id`),
  KEY `goods_id` (`goods_id`),
  CONSTRAINT `service_goods_ibfk_1` FOREIGN KEY (`service_id`) REFERENCES `services` (`id`),
  CONSTRAINT `service_goods_ibfk_2` FOREIGN KEY (`goods_id`) REFERENCES `goods` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='服务项目与商品的绑定关系表';

-- ============================================================================
-- 50. shipments：销售订单物流发货信息表
-- ============================================================================
CREATE TABLE `shipments` (
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `carrier` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '物流承运商名称',
  `tracking` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '物流运单号',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  PRIMARY KEY (`sale_id`),
  CONSTRAINT `shipments_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='销售订单物流发货信息表';

-- ============================================================================
-- 51. store_charges：到店扫码买单附加信息表
-- ============================================================================
CREATE TABLE `store_charges` (
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  `note` varchar(120) COLLATE utf8mb4_bin NOT NULL COMMENT '业务备注',
  PRIMARY KEY (`sale_id`),
  CONSTRAINT `store_charges_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='到店扫码买单附加信息表';

-- ============================================================================
-- 52. vehicle_profile：车辆里程、品牌和启用状态扩展表
-- ============================================================================
CREATE TABLE `vehicle_profile` (
  `vehicle_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆编号',
  `mileage` int NOT NULL COMMENT '车辆当前里程，单位：公里',
  `brand` varchar(60) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆品牌',
  `active` int NOT NULL DEFAULT '1' COMMENT '是否启用：1 启用，0 停用',
  PRIMARY KEY (`vehicle_id`),
  CONSTRAINT `vehicle_profile_ibfk_1` FOREIGN KEY (`vehicle_id`) REFERENCES `vehicles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='车辆里程、品牌和启用状态扩展表';

-- ============================================================================
-- 53. vouchers：会员持有的卡券实例表
-- ============================================================================
CREATE TABLE `vouchers` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `member_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `type_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '卡券类型编号',
  `batch_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '所属批次编号',
  `kind` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务类型',
  `face_value` int NOT NULL COMMENT '卡券发行时的面值或次数',
  `remaining` int NOT NULL COMMENT '卡券当前剩余面值或次数',
  `expires_at` bigint NOT NULL COMMENT '失效时间，Unix 毫秒时间戳',
  `state` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '业务状态',
  PRIMARY KEY (`id`),
  KEY `type_id` (`type_id`),
  KEY `batch_id` (`batch_id`),
  KEY `idx_vouchers_member_state` (`member_id`,`state`,`expires_at`),
  CONSTRAINT `vouchers_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `vouchers_ibfk_2` FOREIGN KEY (`type_id`) REFERENCES `coupon_types` (`id`),
  CONSTRAINT `vouchers_ibfk_3` FOREIGN KEY (`batch_id`) REFERENCES `issue_batches` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='会员持有的卡券实例表';

-- ============================================================================
-- 54. workorders：预约及维修工单主表
-- ============================================================================
CREATE TABLE `workorders` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '维修工单唯一编号',
  `memberId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '会员账号编号',
  `vehicleId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆编号',
  `plate` varchar(8) COLLATE utf8mb4_bin NOT NULL COMMENT '车辆牌照号码',
  `serviceId` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目编号',
  `serviceName` varchar(24) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目名称快照',
  `priceFen` int NOT NULL COMMENT '服务价格，单位：分',
  `visitDate` char(10) COLLATE utf8mb4_bin NOT NULL COMMENT '预约到店日期，格式：yyyy-MM-dd',
  `slot` char(5) COLLATE utf8mb4_bin NOT NULL COMMENT '预约时间段，格式：HH:mm',
  `cardId` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '服务次卡编号，可为空',
  `staffId` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '负责工单的员工账号编号，可为空',
  `status` varchar(12) COLLATE utf8mb4_bin NOT NULL COMMENT '工单状态：pending、working、done 或 canceled',
  `createdAt` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `idx_orders_member_created` (`memberId`,`createdAt`),
  KEY `idx_orders_vehicle_slot` (`vehicleId`,`visitDate`,`slot`),
  KEY `idx_orders_status_created` (`status`,`createdAt`),
  KEY `idx_orders_card_status` (`cardId`,`status`),
  KEY `fk_orders_service` (`serviceId`),
  KEY `fk_orders_staff` (`staffId`),
  KEY `idx_workorders_created_id` (`createdAt`,`id`),
  CONSTRAINT `fk_orders_card` FOREIGN KEY (`cardId`) REFERENCES `cards` (`id`),
  CONSTRAINT `fk_orders_member` FOREIGN KEY (`memberId`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_orders_service` FOREIGN KEY (`serviceId`) REFERENCES `services` (`id`),
  CONSTRAINT `fk_orders_staff` FOREIGN KEY (`staffId`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_orders_vehicle` FOREIGN KEY (`vehicleId`) REFERENCES `vehicles` (`id`),
  CONSTRAINT `chk_orders_price` CHECK ((`priceFen` between 0 and 9999999)),
  CONSTRAINT `chk_orders_status` CHECK ((`status` in (_utf8mb4'pending',_utf8mb4'working',_utf8mb4'done',_utf8mb4'canceled')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='预约及维修工单主表';

-- ============================================================================
-- 55. wx_sale_ids：微信支付商户单号与销售订单映射表
-- ============================================================================
CREATE TABLE `wx_sale_ids` (
  `trade_no` char(32) COLLATE utf8mb4_bin NOT NULL COMMENT '微信支付商户订单号',
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  PRIMARY KEY (`trade_no`),
  UNIQUE KEY `sale_id` (`sale_id`),
  CONSTRAINT `wx_sale_ids_ibfk_1` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='微信支付商户单号与销售订单映射表';

-- ============================================================================
-- 56. service_lines：工单包含的服务项目明细表
-- ============================================================================
CREATE TABLE `service_lines` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `work_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '维修工单编号',
  `service_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '服务项目编号',
  `name` varchar(80) COLLATE utf8mb4_bin NOT NULL COMMENT '名称',
  `price_fen` int NOT NULL COMMENT '单价或价格，单位：分',
  PRIMARY KEY (`id`),
  KEY `work_id` (`work_id`),
  KEY `service_id` (`service_id`),
  CONSTRAINT `service_lines_ibfk_1` FOREIGN KEY (`work_id`) REFERENCES `workorders` (`id`),
  CONSTRAINT `service_lines_ibfk_2` FOREIGN KEY (`service_id`) REFERENCES `services` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='工单包含的服务项目明细表';

-- ============================================================================
-- 57. service_sale：维修工单与销售订单关联表
-- ============================================================================
CREATE TABLE `service_sale` (
  `work_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '维修工单编号',
  `sale_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '销售订单编号',
  PRIMARY KEY (`work_id`),
  UNIQUE KEY `sale_id` (`sale_id`),
  CONSTRAINT `service_sale_ibfk_1` FOREIGN KEY (`work_id`) REFERENCES `workorders` (`id`),
  CONSTRAINT `service_sale_ibfk_2` FOREIGN KEY (`sale_id`) REFERENCES `sales` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='维修工单与销售订单关联表';

-- ============================================================================
-- 58. visit_store：维修工单与到店门店关联表
-- ============================================================================
CREATE TABLE `visit_store` (
  `order_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '维修工单编号',
  `store_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '门店编号',
  PRIMARY KEY (`order_id`),
  KEY `store_id` (`store_id`),
  CONSTRAINT `visit_store_ibfk_1` FOREIGN KEY (`order_id`) REFERENCES `workorders` (`id`),
  CONSTRAINT `visit_store_ibfk_2` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='维修工单与到店门店关联表';

-- ============================================================================
-- 59. voucher_log：卡券发放、转赠、核销和退款流水表
-- ============================================================================
CREATE TABLE `voucher_log` (
  `id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '业务记录唯一编号',
  `voucher_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '发生变动的卡券编号',
  `actor_id` varchar(40) COLLATE utf8mb4_bin NOT NULL COMMENT '执行操作的账号编号',
  `recipient_id` varchar(40) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '卡券接收方账号编号',
  `event_name` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '卡券流水事件名称',
  `amount` int NOT NULL COMMENT '本次事件影响的卡券面值或次数',
  `created_at` bigint NOT NULL COMMENT '创建时间，Unix 毫秒时间戳',
  PRIMARY KEY (`id`),
  KEY `voucher_id` (`voucher_id`),
  CONSTRAINT `voucher_log_ibfk_1` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='卡券发放、转赠、核销和退款流水表';

-- ============================================================================
-- 必要初始化数据
-- ============================================================================
INSERT INTO `shoplock` (`id`) VALUES (1);
INSERT INTO `stores` (`id`, `name`, `address`, `active`) VALUES ('MAIN', '振远汽修', '请填写门店地址', 1);
INSERT INTO `goods_categories` (`id`, `name`, `active`) VALUES ('BASE', '汽车用品', 1);
INSERT INTO `coupon_groups` (`id`, `name`, `active`) VALUES ('BASE', '门店卡券', 1);
INSERT INTO `service_categories` (`id`, `name`, `active`) VALUES ('SC0', '清洗', 1);
INSERT INTO `service_categories` (`id`, `name`, `active`) VALUES ('SC1', '养护', 1);
INSERT INTO `service_categories` (`id`, `name`, `active`) VALUES ('SC2', '检测', 1);

SET FOREIGN_KEY_CHECKS = 1;