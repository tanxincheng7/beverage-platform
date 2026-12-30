-- =====================================================================
-- V1__init.sql — 饮料 B2B 订货 + SFA + 二级分销 + 赊销系统 初始表结构
-- 约定：
--   1. 引擎 InnoDB，字符集 utf8mb4，排序 utf8mb4_0900_ai_ci，时区 Asia/Shanghai
--   2. 金额统一 DECIMAL(12,2)；主键 BIGINT（MyBatis-Plus 雪花 ASSIGN_ID 由应用写入）
--   3. 账本类表只增不删，必带 UNIQUE KEY (idempotent_key)
--   4. 已提交的迁移脚本严禁修改，后续变更走 V2__xxx.sql
-- =====================================================================

-- ---------------------------------------------------------------------
-- 一、系统与权限
-- ---------------------------------------------------------------------

CREATE TABLE sys_user (
    id                  BIGINT       NOT NULL COMMENT '用户ID',
    phone               VARCHAR(20)  NOT NULL COMMENT '手机号（唯一主账号锚点）',
    password_hash       VARCHAR(100) NOT NULL COMMENT '密码哈希（BCrypt）',
    nickname            VARCHAR(64)  NULL COMMENT '昵称',
    avatar_url          VARCHAR(255) NULL COMMENT '头像',
    user_type           VARCHAR(20)  NOT NULL DEFAULT 'STORE' COMMENT '账号类型：INTERNAL 内部员工 / STORE 门店用户 / DIST 推广员',
    wechat_unionid      VARCHAR(64)  NULL COMMENT '微信开放平台 unionid',
    wechat_openid_mp    VARCHAR(64)  NULL COMMENT '小程序 openid',
    wechat_openid_app   VARCHAR(64)  NULL COMMENT 'App openid',
    status              VARCHAR(16)  NOT NULL DEFAULT 'ENABLED' COMMENT '状态：ENABLED/DISABLED/DELETED（账号注销）',
    last_login_time     DATETIME     NULL COMMENT '最近登录时间',
    remark              VARCHAR(255) NULL COMMENT '备注',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0/1',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_phone (phone),
    KEY idx_sys_user_unionid (wechat_unionid),
    KEY idx_sys_user_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统用户';

CREATE TABLE sys_role (
    id                  BIGINT       NOT NULL COMMENT '角色ID',
    code                VARCHAR(32)  NOT NULL COMMENT '角色编码：SUPER_ADMIN/ADMIN/FINANCE/WAREHOUSE/SALES_MANAGER/SALESMAN/PROMOTER/STORE_OWNER/STORE_STAFF',
    name                VARCHAR(64)  NOT NULL COMMENT '角色名称',
    sort                INT          NOT NULL DEFAULT 0,
    status              TINYINT      NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
    remark              VARCHAR(255) NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_role_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统角色';

CREATE TABLE sys_permission (
    id                  BIGINT       NOT NULL COMMENT '权限ID',
    parent_id           BIGINT       NOT NULL DEFAULT 0 COMMENT '父权限ID，0 为根',
    code                VARCHAR(64)  NOT NULL COMMENT '权限标识，如 order:view / auth:smoke',
    name                VARCHAR(64)  NOT NULL COMMENT '权限名称',
    type                VARCHAR(16)  NOT NULL DEFAULT 'API' COMMENT '类型：MENU/BUTTON/API',
    path                VARCHAR(255) NULL COMMENT '接口路径或前端路由',
    http_method         VARCHAR(10)  NULL COMMENT 'HTTP 方法（API 类型）',
    sort                INT          NOT NULL DEFAULT 0,
    status              TINYINT      NOT NULL DEFAULT 1,
    remark              VARCHAR(255) NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_permission_code (code),
    KEY idx_sys_permission_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统权限';

CREATE TABLE sys_user_role (
    id                  BIGINT       NOT NULL,
    user_id             BIGINT       NOT NULL,
    role_id             BIGINT       NOT NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_role (user_id, role_id),
    KEY idx_sys_user_role_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户-角色关联';

CREATE TABLE sys_role_permission (
    id                  BIGINT       NOT NULL,
    role_id             BIGINT       NOT NULL,
    permission_id       BIGINT       NOT NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_role_permission (role_id, permission_id),
    KEY idx_sys_role_permission_perm (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色-权限关联';

CREATE TABLE sys_config (
    id                  BIGINT        NOT NULL,
    config_key          VARCHAR(64)   NOT NULL COMMENT '配置键',
    config_value        VARCHAR(1024) NOT NULL COMMENT '配置值',
    description         VARCHAR(255)  NULL COMMENT '说明',
    editable            TINYINT       NOT NULL DEFAULT 1 COMMENT '是否允许后台修改 1/0',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_config_key (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统配置';

CREATE TABLE biz_notify_log (
    id                  BIGINT        NOT NULL,
    biz_type            VARCHAR(32)   NOT NULL COMMENT '业务类型：ORDER/CANVAS/RETURN/CREDIT/COMMISSION 等',
    biz_id              BIGINT        NULL COMMENT '业务ID',
    template_code       VARCHAR(64)   NULL COMMENT '模板编码',
    channel             VARCHAR(20)   NOT NULL COMMENT '渠道：SMS/WECHAT_TEMPLATE/IN_APP',
    receiver_type       VARCHAR(20)   NULL COMMENT '接收方类型：USER/STORE_OWNER/SALESMAN',
    receiver_id         BIGINT        NULL COMMENT '接收方ID',
    receiver_phone_mask VARCHAR(20)   NULL COMMENT '脱敏手机号（禁止明文）',
    content             VARCHAR(1000) NULL COMMENT '通知内容（脱敏）',
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键',
    status              VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED',
    retry_count         INT           NOT NULL DEFAULT 0,
    error_msg           VARCHAR(500)  NULL,
    sent_time           DATETIME      NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notify_idempotent (idempotent_key),
    KEY idx_notify_biz (biz_type, biz_id),
    KEY idx_notify_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知发送日志';

-- ---------------------------------------------------------------------
-- 二、门店与多对多主子账号、离职交接
-- ---------------------------------------------------------------------

CREATE TABLE biz_store (
    id                  BIGINT        NOT NULL,
    store_no            VARCHAR(32)   NOT NULL COMMENT '门店编号',
    store_name          VARCHAR(128)  NOT NULL COMMENT '门店名称',
    owner_user_id       BIGINT        NULL COMMENT '主账号（OWNER）用户ID',
    contact_name        VARCHAR(64)   NULL COMMENT '联系人',
    contact_phone       VARCHAR(20)   NULL COMMENT '联系电话',
    province_code       VARCHAR(12)   NOT NULL DEFAULT '' COMMENT '省编码',
    province_name       VARCHAR(32)   NULL,
    city_code           VARCHAR(12)   NOT NULL DEFAULT '' COMMENT '市编码',
    city_name           VARCHAR(32)   NULL,
    district_code       VARCHAR(12)   NULL,
    district_name       VARCHAR(32)   NULL,
    address             VARCHAR(255)  NULL COMMENT '详细地址',
    lng                 DECIMAL(10,6) NULL COMMENT '经度（gcj02）',
    lat                 DECIMAL(10,6) NULL COMMENT '纬度（gcj02）',
    coordinate_system   VARCHAR(10)   NOT NULL DEFAULT 'gcj02' COMMENT '坐标系固定 gcj02',
    auth_status         VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT '认证状态：PENDING/APPROVED/REJECTED',
    license_url         VARCHAR(255)  NULL COMMENT '营业执照图片',
    storefront_url      VARCHAR(255)  NULL COMMENT '门头照图片',
    auth_submit_time    DATETIME      NULL,
    auth_time           DATETIME      NULL,
    auth_by             BIGINT        NULL,
    auth_remark         VARCHAR(255)  NULL,
    customer_level      VARCHAR(32)   NOT NULL DEFAULT 'STANDARD' COMMENT '客户等级（区域价/等级价匹配用）',
    default_warehouse_id BIGINT       NULL COMMENT '默认匹配仓库',
    salesman_id         BIGINT        NULL COMMENT '归属业务员（NULL=公海）',
    bind_time           DATETIME      NULL COMMENT '绑定归属时间',
    last_order_at       DATETIME      NULL COMMENT '最近下单时间（公海回收依据）',
    status              VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    remark              VARCHAR(255)  NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_store_no (store_no),
    KEY idx_store_owner (owner_user_id),
    KEY idx_store_salesman (salesman_id),
    KEY idx_store_auth (auth_status),
    KEY idx_store_region (province_code, city_code),
    KEY idx_store_last_order (salesman_id, last_order_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店档案';

CREATE TABLE biz_store_member (
    id                  BIGINT       NOT NULL,
    store_id            BIGINT       NOT NULL COMMENT '门店ID',
    user_id             BIGINT       NOT NULL COMMENT '用户ID',
    member_role         VARCHAR(16)  NOT NULL DEFAULT 'STAFF' COMMENT 'OWNER 主账号 / STAFF 店员或家属',
    is_default          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否用户默认收货门店',
    status              VARCHAR(16)  NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_store_member (store_id, user_id),
    KEY idx_store_member_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店成员（多对多主子账号）';

CREATE TABLE biz_handover_log (
    id                  BIGINT        NOT NULL,
    biz_type            VARCHAR(20)   NOT NULL COMMENT '交接类型：STORE/ASSISTED_ORDER/COMMISSION/CREDIT_DEBT/ALL',
    from_user_id        BIGINT        NOT NULL COMMENT '离职业务员',
    to_user_id          BIGINT        NOT NULL COMMENT '接收业务员',
    operator_id         BIGINT        NOT NULL COMMENT '操作管理员',
    transfer_count      INT           NOT NULL DEFAULT 0 COMMENT '迁移数量',
    biz_ids             JSON          NULL COMMENT '迁移业务ID清单',
    snapshot            JSON          NULL COMMENT '迁移前归属快照',
    remark              VARCHAR(255)  NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_handover_from (from_user_id),
    KEY idx_handover_to (to_user_id),
    KEY idx_handover_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='离职一键交接审计日志';

-- ---------------------------------------------------------------------
-- 三、商品、价格、买赠与库存
-- ---------------------------------------------------------------------

CREATE TABLE biz_category (
    id                  BIGINT       NOT NULL,
    parent_id           BIGINT       NOT NULL DEFAULT 0,
    name                VARCHAR(64)  NOT NULL,
    icon                VARCHAR(255) NULL,
    sort                INT          NOT NULL DEFAULT 0,
    status              VARCHAR(16)  NOT NULL DEFAULT 'ENABLED',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_category_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品分类';

CREATE TABLE biz_product_spu (
    id                  BIGINT        NOT NULL,
    category_id         BIGINT        NOT NULL,
    spu_code            VARCHAR(64)   NOT NULL,
    name                VARCHAR(128)  NOT NULL,
    brand               VARCHAR(64)   NULL,
    unit                VARCHAR(16)   NOT NULL DEFAULT '箱' COMMENT '销售单元（整箱）',
    spec                VARCHAR(128)  NULL,
    main_image          VARCHAR(255)  NULL,
    images              JSON          NULL,
    description         TEXT          NULL,
    status              VARCHAR(16)   NOT NULL DEFAULT 'ON_SHELF' COMMENT 'ON_SHELF/OFF_SHELF',
    sort                INT           NOT NULL DEFAULT 0,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_spu_code (spu_code),
    KEY idx_spu_category (category_id),
    KEY idx_spu_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品 SPU';

CREATE TABLE biz_product_sku (
    id                  BIGINT        NOT NULL,
    spu_id              BIGINT        NOT NULL,
    sku_code            VARCHAR(64)   NOT NULL,
    name                VARCHAR(128)  NOT NULL,
    flavor              VARCHAR(64)   NULL COMMENT '口味',
    spec                VARCHAR(128)  NULL COMMENT '规格',
    box_qty             INT           NOT NULL DEFAULT 1 COMMENT '每箱数量（瓶/罐）',
    base_price          DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '整箱基础价',
    moq                 INT           NOT NULL DEFAULT 1 COMMENT '起订箱数',
    mix_group           VARCHAR(32)   NULL COMMENT '混批组（同组可跨口味混批）',
    weight              DECIMAL(10,2) NULL COMMENT '单箱重量 kg',
    status              VARCHAR(16)   NOT NULL DEFAULT 'ON_SHELF',
    sort                INT           NOT NULL DEFAULT 0,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sku_code (sku_code),
    KEY idx_sku_spu (spu_id),
    KEY idx_sku_mix (mix_group)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品 SKU（整箱）';

CREATE TABLE biz_sku_area_rule (
    id                  BIGINT       NOT NULL,
    target_type         VARCHAR(8)   NOT NULL DEFAULT 'SKU' COMMENT '作用对象：SPU/SKU',
    target_id           BIGINT       NOT NULL COMMENT '对象ID',
    rule_type           VARCHAR(8)   NOT NULL COMMENT 'ALLOW 允许售 / DENY 禁止售',
    province_code       VARCHAR(12)  NOT NULL DEFAULT '' COMMENT '省编码（空=全部）',
    city_code           VARCHAR(12)  NOT NULL DEFAULT '' COMMENT '市编码（空=全省）',
    status              TINYINT      NOT NULL DEFAULT 1,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    PRIMARY KEY (id),
    KEY idx_area_target (target_type, target_id),
    KEY idx_area_region (province_code, city_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU 区域限售规则（防串货）';

CREATE TABLE biz_sku_store_price (
    id                  BIGINT        NOT NULL,
    sku_id              BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    price               DECIMAL(12,2) NOT NULL COMMENT '单店专属价（第 1 优先级）',
    effective_start     DATETIME      NULL,
    effective_end       DATETIME      NULL,
    status              TINYINT       NOT NULL DEFAULT 1,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sku_store_price (sku_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU 单店专属价';

CREATE TABLE biz_sku_tier_region_price (
    id                  BIGINT        NOT NULL,
    sku_id              BIGINT        NOT NULL,
    customer_level      VARCHAR(32)   NOT NULL DEFAULT '' COMMENT '客户等级（空=不限）',
    province_code       VARCHAR(12)   NOT NULL DEFAULT '' COMMENT '省编码（空=不限）',
    city_code           VARCHAR(12)   NOT NULL DEFAULT '' COMMENT '市编码（空=不限）',
    price               DECIMAL(12,2) NOT NULL COMMENT '客户等级/区域价（第 2 优先级）',
    priority            INT           NOT NULL DEFAULT 0 COMMENT '同档次优先级（大者优先）',
    status              TINYINT       NOT NULL DEFAULT 1,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    KEY idx_tier_sku (sku_id),
    KEY idx_tier_region (province_code, city_code),
    KEY idx_tier_level (customer_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU 客户等级/区域价';

CREATE TABLE biz_sku_ladder_price (
    id                  BIGINT        NOT NULL,
    sku_id              BIGINT        NOT NULL,
    min_qty             INT           NOT NULL COMMENT '最小箱数（含）',
    max_qty             INT           NULL COMMENT '最大箱数（含，空=无上限）',
    price               DECIMAL(12,2) NOT NULL COMMENT '整箱阶梯价（第 3 优先级）',
    status              TINYINT       NOT NULL DEFAULT 1,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ladder_sku_min (sku_id, min_qty)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU 整箱阶梯价';

CREATE TABLE biz_store_favorite (
    id                  BIGINT       NOT NULL,
    store_id            BIGINT       NOT NULL,
    sku_id              BIGINT       NOT NULL,
    freq_count          INT          NOT NULL DEFAULT 0 COMMENT '历史购买次数（常购清单）',
    last_order_time     DATETIME     NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_favorite_store_sku (store_id, sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店常购清单';

CREATE TABLE biz_promo_gift_rule (
    id                  BIGINT        NOT NULL,
    name                VARCHAR(128)  NOT NULL,
    rule_type           VARCHAR(20)   NOT NULL COMMENT 'BUY_X_GIFT_Y 买X送Y / FULL_AMOUNT_GIFT 满额送',
    main_sku_id         BIGINT        NULL COMMENT '适用主品 SKU（空=全部主品）',
    gift_sku_id         BIGINT        NOT NULL COMMENT '赠品 SKU',
    threshold_qty       INT           NULL COMMENT '门槛箱数（买 X 箱）',
    threshold_amount    DECIMAL(12,2) NULL COMMENT '门槛金额（满额）',
    gift_qty            INT           NOT NULL DEFAULT 1 COMMENT '赠品箱数/份数（送 Y）',
    per_tier            TINYINT       NOT NULL DEFAULT 1 COMMENT '是否按门槛倍数重复叠加 1/0',
    max_gift_qty        INT           NULL COMMENT '单次赠品上限',
    start_time          DATETIME      NULL,
    end_time            DATETIME      NULL,
    priority            INT           NOT NULL DEFAULT 0,
    status              VARCHAR(16)   NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
    remark              VARCHAR(255)  NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_gift_status_time (status, start_time, end_time),
    KEY idx_gift_main_sku (main_sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='买赠/满赠规则';

CREATE TABLE biz_warehouse (
    id                  BIGINT       NOT NULL,
    warehouse_no        VARCHAR(32)  NOT NULL,
    name                VARCHAR(128) NOT NULL,
    type                VARCHAR(16)  NOT NULL DEFAULT 'REGION' COMMENT 'FACTORY 总厂 / REGION 区域仓',
    province_code       VARCHAR(12)  NOT NULL DEFAULT '',
    city_code           VARCHAR(12)  NOT NULL DEFAULT '',
    address             VARCHAR(255) NULL,
    contact_name        VARCHAR(64)  NULL,
    contact_phone       VARCHAR(20)  NULL,
    is_default          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否兜底默认仓',
    sort                INT          NOT NULL DEFAULT 0,
    status              VARCHAR(16)  NOT NULL DEFAULT 'ENABLED',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_warehouse_no (warehouse_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库';

CREATE TABLE biz_warehouse_coverage (
    id                  BIGINT       NOT NULL,
    warehouse_id        BIGINT       NOT NULL,
    province_code       VARCHAR(12)  NOT NULL,
    city_code           VARCHAR(12)  NOT NULL DEFAULT '' COMMENT '空=全省',
    priority            INT          NOT NULL DEFAULT 0 COMMENT '匹配优先级（大者优先）',
    status              TINYINT      NOT NULL DEFAULT 1,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_coverage_wh_region (warehouse_id, province_code, city_code),
    KEY idx_coverage_region (province_code, city_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库覆盖区域';

CREATE TABLE biz_warehouse_stock (
    id                  BIGINT       NOT NULL,
    warehouse_id        BIGINT       NOT NULL,
    sku_id              BIGINT       NOT NULL,
    physical_qty        INT          NOT NULL DEFAULT 0 COMMENT '良品物理库存（箱）',
    locked_qty          INT          NOT NULL DEFAULT 0 COMMENT '下单锁定库存（箱）',
    available_qty       INT          NOT NULL DEFAULT 0 COMMENT '可用库存 = physical_qty - locked_qty',
    scrap_qty           INT          NOT NULL DEFAULT 0 COMMENT '报损/隔离库存',
    version             INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_wh_sku (warehouse_id, sku_id),
    KEY idx_stock_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库 SKU 库存';

CREATE TABLE biz_stock_log (
    id                  BIGINT       NOT NULL,
    warehouse_id        BIGINT       NOT NULL,
    sku_id              BIGINT       NOT NULL,
    log_type            VARCHAR(32)  NOT NULL COMMENT 'PURCHASE_IN/ORDER_LOCK/ORDER_RELEASE/ORDER_OUT/RETURN_GOOD_IN/RETURN_SCRAP_IN/TRANSFER_OUT/TRANSFER_IN/ADJUST',
    change_qty          INT          NOT NULL COMMENT '变动箱数（正入负出）',
    before_qty          INT          NOT NULL DEFAULT 0 COMMENT '变动前良品物理库存',
    after_qty           INT          NOT NULL DEFAULT 0 COMMENT '变动后良品物理库存',
    biz_type            VARCHAR(32)  NULL COMMENT '业务类型：ORDER/RETURN/TRANSFER/ADJUST',
    biz_id              BIGINT       NULL COMMENT '业务单据ID',
    biz_no              VARCHAR(64)  NULL COMMENT '业务单号',
    operator_id         BIGINT       NULL,
    remark              VARCHAR(255) NULL,
    idempotent_key      VARCHAR(128) NOT NULL COMMENT '幂等键',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_log_idempotent (idempotent_key),
    KEY idx_stock_log_wh_sku (warehouse_id, sku_id),
    KEY idx_stock_log_biz (biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存变动流水（只增不删）';

CREATE TABLE biz_stock_transfer (
    id                  BIGINT       NOT NULL,
    transfer_no         VARCHAR(32)  NOT NULL,
    from_warehouse_id   BIGINT       NOT NULL,
    to_warehouse_id     BIGINT       NOT NULL,
    items               JSON         NOT NULL COMMENT '调拨明细 [{skuId, qty}]',
    total_qty           INT          NOT NULL DEFAULT 0,
    status              VARCHAR(16)  NOT NULL DEFAULT 'WAIT_SHIP' COMMENT 'WAIT_SHIP/IN_TRANSIT/COMPLETED/CANCELLED',
    operator_id         BIGINT       NULL,
    shipped_time        DATETIME     NULL,
    received_time       DATETIME     NULL,
    remark              VARCHAR(255) NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_transfer_no (transfer_no),
    KEY idx_transfer_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存调拨单';

CREATE TABLE biz_freight_template (
    id                  BIGINT        NOT NULL,
    name                VARCHAR(128)  NOT NULL,
    charge_type         VARCHAR(16)   NOT NULL DEFAULT 'FIXED' COMMENT 'FIXED 固定运费 / FREE 免运费 / BY_AMOUNT 满额包邮',
    base_fee            DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '基础运费',
    free_threshold      DECIMAL(12,2) NULL COMMENT '满额包邮门槛',
    region_rules        JSON          NULL COMMENT '按省/市覆盖规则 [{provinceCode, cityCode, fee}]',
    status              TINYINT       NOT NULL DEFAULT 1,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运费模板';

-- ---------------------------------------------------------------------
-- 四、订单、售后、支付
-- ---------------------------------------------------------------------

CREATE TABLE biz_order (
    id                      BIGINT        NOT NULL,
    order_no                VARCHAR(32)   NOT NULL COMMENT '订单号',
    source                  VARCHAR(16)   NOT NULL DEFAULT 'SELF' COMMENT 'SELF 自助下单 / ASSISTED 业务员代下单(模式A)',
    store_id                BIGINT        NOT NULL,
    store_name              VARCHAR(128)  NULL COMMENT '门店名称快照',
    user_id                 BIGINT        NOT NULL COMMENT '下单人用户ID',
    salesman_id             BIGINT        NULL COMMENT '归属/代下单业务员',
    status                  VARCHAR(24)   NOT NULL COMMENT 'WAIT_OWNER_CONFIRM/WAIT_PAY/PAID_WAIT_PICK/PICKING/SHIPPED/RECEIVED/COMPLETED/CANCELLED/REFUNDING/REFUNDED',
    settlement_type         VARCHAR(16)   NOT NULL DEFAULT 'CASH' COMMENT 'CASH 现结 / CREDIT 赊销',
    pay_channel             VARCHAR(24)   NULL COMMENT 'WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP/OFFLINE_TRANSFER/CREDIT',
    offline_verify_status   VARCHAR(16)   NOT NULL DEFAULT 'NOT_REQUIRED' COMMENT 'NOT_REQUIRED/WAIT_VERIFY/VERIFIED/REJECTED',
    delivery_type           VARCHAR(24)   NOT NULL DEFAULT 'OWN_DELIVERY' COMMENT 'THIRD_PARTY_LOGISTICS/OWN_DELIVERY/STORE_PICKUP',
    warehouse_id            BIGINT        NULL COMMENT '发货仓',
    receiver_name           VARCHAR(64)   NULL,
    receiver_phone          VARCHAR(20)   NULL,
    receiver_province_code  VARCHAR(12)   NULL,
    receiver_province_name  VARCHAR(32)   NULL,
    receiver_city_code      VARCHAR(12)   NULL,
    receiver_city_name      VARCHAR(32)   NULL,
    receiver_district_code  VARCHAR(12)   NULL,
    receiver_district_name  VARCHAR(32)   NULL,
    receiver_address        VARCHAR(255)  NULL,
    receiver_lng            DECIMAL(10,6) NULL,
    receiver_lat            DECIMAL(10,6) NULL,
    freight_template_id     BIGINT        NULL,
    freight_amount          DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '运费快照',
    goods_amount            DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '主品实付净额（不含运费、赠品为 0 元）',
    gift_ref_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '赠品参考正价合计快照',
    total_amount            DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '订单应付总额 = goods_amount + freight_amount',
    paid_amount             DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已实付/已扣授信金额',
    refunded_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已退款金额',
    credit_account_id       BIGINT        NULL COMMENT '赊销授信账户',
    credit_frozen_amount    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '赊销冻结额度',
    owner_confirm_user_id   BIGINT        NULL COMMENT '老板确认人（赊销代下单）',
    owner_confirm_time      DATETIME      NULL,
    owner_confirm_ip        VARCHAR(45)   NULL,
    cancel_type             VARCHAR(24)   NULL COMMENT 'SELF_INSTANT_REFUND/USER_CANCEL/TIMEOUT_CANCEL/ADMIN_CANCEL/AFTER_SALE_REFUND',
    cancel_time             DATETIME      NULL,
    cancel_reason           VARCHAR(255)  NULL,
    lock_expire_time        DATETIME      NULL COMMENT '锁库/支付有效期（代下单 24h）',
    pay_time                DATETIME      NULL,
    offline_verify_time     DATETIME      NULL,
    offline_verify_by       BIGINT        NULL,
    pick_time               DATETIME      NULL COMMENT '开始配货时间（锁单）',
    shipped_time            DATETIME      NULL,
    received_time           DATETIME      NULL,
    completed_time          DATETIME      NULL,
    bill_id                 BIGINT        NULL COMMENT '所属月结账单',
    bill_month              CHAR(7)       NULL COMMENT '账单归属月 YYYY-MM',
    remark                  VARCHAR(500)  NULL,
    version                 INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    create_time             DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time             DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by               BIGINT        NULL,
    update_by               BIGINT        NULL,
    deleted                 TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_order_store_status (store_id, status),
    KEY idx_order_status_time (status, create_time),
    KEY idx_order_salesman (salesman_id),
    KEY idx_order_credit_account (credit_account_id),
    KEY idx_order_bill (bill_id),
    KEY idx_order_lock_expire (status, lock_expire_time),
    KEY idx_order_shipped (status, shipped_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单主表';

CREATE TABLE biz_order_item (
    id                  BIGINT        NOT NULL,
    order_id            BIGINT        NOT NULL,
    item_type           VARCHAR(16)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL 主品 / GIFT 赠品',
    sku_id              BIGINT        NOT NULL,
    spu_id              BIGINT        NULL,
    sku_name            VARCHAR(128)  NOT NULL COMMENT 'SKU 名称快照',
    spec                VARCHAR(128)  NULL,
    image_url           VARCHAR(255)  NULL,
    box_qty             INT           NOT NULL DEFAULT 1 COMMENT '每箱数量快照',
    qty                 INT           NOT NULL COMMENT '数量（箱）',
    unit_price          DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '单价快照（赠品为 0）',
    price_type          VARCHAR(24)   NULL COMMENT 'BASE/LADDER/TIER_REGION/STORE_SPECIFIC（赠品为空）',
    line_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '行金额 = unit_price * qty',
    gift_ref_price      DECIMAL(12,2) NULL COMMENT '赠品参考正价快照（按箱）',
    gift_rule_id        BIGINT        NULL COMMENT '关联买赠规则',
    gift_parent_line_id BIGINT        NULL COMMENT '触发该赠品的主品明细ID',
    refunded_qty        INT           NOT NULL DEFAULT 0 COMMENT '已退箱数',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_order_item_order (order_id),
    KEY idx_order_item_sku (sku_id),
    KEY idx_order_item_type (order_id, item_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单明细快照';

CREATE TABLE biz_return_order (
    id                   BIGINT        NOT NULL,
    return_no            VARCHAR(32)   NOT NULL,
    order_id             BIGINT        NOT NULL,
    store_id             BIGINT        NOT NULL,
    user_id              BIGINT        NOT NULL COMMENT '申请人',
    return_type          VARCHAR(20)   NOT NULL COMMENT 'RETURN_GOODS 整箱退货 / DAMAGE_REFUND 破损仅退款',
    status               VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED/GOODS_RECEIVED/COMPLETED/CANCELLED',
    is_whole_order       TINYINT       NOT NULL DEFAULT 0 COMMENT '是否整单全退（决定退运费）',
    reason               VARCHAR(255)  NULL,
    description          VARCHAR(500)  NULL,
    evidence_images      JSON          NULL COMMENT '破损凭证照片等',
    goods_refund_amount  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '主品应退金额',
    freight_refund_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '退还运费（仅整单全退/整单未配货取消）',
    gift_deduct_amount   DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本次赠品扣减金额',
    actual_refund_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本次实退金额（扣减后，最低 0）',
    gift_debt_amount     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本单产生的赠品欠款差额',
    refund_type          VARCHAR(20)   NULL COMMENT 'ORIGINAL/PREPAY/MANUAL_REFUND/CREDIT_RELEASE',
    refund_id            BIGINT        NULL COMMENT '关联退款记录ID',
    audit_by             BIGINT        NULL,
    audit_time           DATETIME      NULL,
    audit_remark         VARCHAR(255)  NULL,
    received_by          BIGINT        NULL,
    received_time        DATETIME      NULL,
    complete_time        DATETIME      NULL,
    version              INT           NOT NULL DEFAULT 0,
    create_time          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by            BIGINT        NULL,
    update_by            BIGINT        NULL,
    deleted              TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_no (return_no),
    KEY idx_return_order (order_id),
    KEY idx_return_store_status (store_id, status),
    KEY idx_return_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后退货单';

CREATE TABLE biz_return_item (
    id                  BIGINT        NOT NULL,
    return_id           BIGINT        NOT NULL,
    order_item_id       BIGINT        NOT NULL,
    sku_id              BIGINT        NOT NULL,
    item_type           VARCHAR(16)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL 主品 / GIFT 赠品',
    qty                 INT           NOT NULL COMMENT '退货箱数',
    unit_price          DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '单价快照',
    refund_amount       DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '该行应退金额（赠品行退回赠品为 0）',
    dispose_type        VARCHAR(16)   NULL COMMENT 'GOOD_STOCK 良品入库 / SCRAP_STOCK 报损入库',
    image_urls          JSON          NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_return_item_return (return_id),
    KEY idx_return_item_order_item (order_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后退货明细';

CREATE TABLE biz_return_gift_deduct (
    id                  BIGINT        NOT NULL,
    order_id            BIGINT        NOT NULL,
    gift_line_id        BIGINT        NOT NULL COMMENT '赠品明细行（biz_order_item.id）',
    return_id           BIGINT        NOT NULL COMMENT '最近一次扣减对应退货单',
    deduct_amount       DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '累计已扣减金额（单调不减）',
    last_mode           VARCHAR(20)   NULL COMMENT '最近处理方式：RETURN_GIFT/DEDUCT_REFUND',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_gift_deduct (order_id, gift_line_id),
    KEY idx_gift_deduct_return (return_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='买赠退货赠品累计扣减（按订单+赠品行唯一）';

CREATE TABLE biz_return_gift_debt (
    id                  BIGINT        NOT NULL,
    order_id            BIGINT        NOT NULL,
    return_id           BIGINT        NOT NULL,
    return_no           VARCHAR(32)   NULL,
    store_id            BIGINT        NOT NULL,
    gift_line_id        BIGINT        NOT NULL,
    debt_amount         DECIMAL(12,2) NOT NULL COMMENT '赠品扣减超出应退金额的差额',
    paid_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已冲抵/已还金额',
    status              VARCHAR(16)   NOT NULL DEFAULT 'UNPAID' COMMENT 'UNPAID/OFFSET/PAID',
    offset_ref          VARCHAR(64)   NULL COMMENT '冲抵来源单号（还款/退款/人工收款）',
    remark              VARCHAR(255)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：giftdebt:{returnId}:{giftLineId}',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_gift_debt_idempotent (idempotent_key),
    KEY idx_gift_debt_order (order_id),
    KEY idx_gift_debt_store_status (store_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='赠品欠款';

CREATE TABLE biz_payment_record (
    id                     BIGINT        NOT NULL,
    payment_no             VARCHAR(32)   NOT NULL COMMENT '支付单号',
    order_id               BIGINT        NOT NULL,
    order_no               VARCHAR(32)   NOT NULL,
    store_id               BIGINT        NOT NULL,
    channel                VARCHAR(24)   NOT NULL COMMENT '真实资金渠道：WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP/OFFLINE_TRANSFER（CREDIT 仅订单结算标识，不写本表）',
    amount                 DECIMAL(12,2) NOT NULL COMMENT '支付金额',
    status                 VARCHAR(16)   NOT NULL DEFAULT 'WAIT_PAY' COMMENT 'WAIT_PAY/PAYING/SUCCESS/FAILED/CLOSED/REFUNDED',
    transaction_id         VARCHAR(64)   NULL COMMENT '第三方交易号（微信/支付宝）',
    out_trade_no           VARCHAR(64)   NULL COMMENT '提交第三方商户订单号',
    prepay_id              VARCHAR(128)  NULL COMMENT '预支付会话ID',
    offline_verify_status  VARCHAR(16)   NOT NULL DEFAULT 'NOT_REQUIRED' COMMENT 'NOT_REQUIRED/WAIT_VERIFY/VERIFIED/REJECTED',
    receipt_urls           JSON          NULL COMMENT '对公转账回单凭证图片',
    payer_account_name     VARCHAR(128)  NULL COMMENT '付款对公户名',
    payer_account_no_mask  VARCHAR(64)   NULL COMMENT '付款账号（脱敏）',
    paid_offline_time      DATETIME      NULL COMMENT '线下转账时间',
    verify_by              BIGINT        NULL COMMENT '财务核销人',
    verify_time            DATETIME      NULL,
    verify_remark          VARCHAR(255)  NULL,
    notify_time            DATETIME      NULL COMMENT '回调时间',
    close_time             DATETIME      NULL,
    refunded_amount        DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已退金额',
    idempotent_key         VARCHAR(128)  NOT NULL COMMENT '幂等键：pay:{orderNo}:{channel}:{attemptNo}',
    create_time            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_no (payment_no),
    UNIQUE KEY uk_payment_idempotent (idempotent_key),
    KEY idx_payment_order (order_id),
    KEY idx_payment_status (status),
    KEY idx_payment_txn (transaction_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付记录';

CREATE TABLE biz_refund_record (
    id                  BIGINT        NOT NULL,
    refund_no           VARCHAR(32)   NOT NULL COMMENT '退款单号',
    payment_id          BIGINT        NULL COMMENT '原支付记录ID（赊销/预存可为空）',
    order_id            BIGINT        NOT NULL,
    order_no            VARCHAR(32)   NULL,
    return_id           BIGINT        NULL COMMENT '关联退货单（自助秒退为空）',
    store_id            BIGINT        NOT NULL,
    biz_type            VARCHAR(24)   NOT NULL DEFAULT 'ORDER_CANCEL' COMMENT 'ORDER_CANCEL/RETURN_GOODS/DAMAGE_REFUND/FREIGHT',
    refund_type         VARCHAR(20)   NOT NULL COMMENT 'ORIGINAL 原路 / PREPAY 退预存 / MANUAL_REFUND 线下退回 / CREDIT_RELEASE 授信释放',
    channel             VARCHAR(24)   NULL COMMENT '原路退款渠道',
    refund_amount       DECIMAL(12,2) NOT NULL COMMENT '退款金额',
    status              VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/SUCCESS/FAILED/CLOSED',
    out_refund_no       VARCHAR(64)   NULL COMMENT '提交第三方商户退款单号',
    third_refund_id     VARCHAR(64)   NULL COMMENT '第三方退款单号',
    reason              VARCHAR(255)  NULL,
    evidence_urls       JSON          NULL COMMENT '线下退回凭证/回单',
    operator_id         BIGINT        NULL,
    success_time        DATETIME      NULL,
    error_msg           VARCHAR(500)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：refund:{returnId}:{refundType}',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_no (refund_no),
    UNIQUE KEY uk_refund_idempotent (idempotent_key),
    KEY idx_refund_order (order_id),
    KEY idx_refund_return (return_id),
    KEY idx_refund_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='退款记录';

-- ---------------------------------------------------------------------
-- 五、赊销授信与预存款
-- ---------------------------------------------------------------------

CREATE TABLE biz_credit_account (
    id                   BIGINT        NOT NULL,
    account_no           VARCHAR(32)   NOT NULL,
    store_id             BIGINT        NOT NULL,
    total_credit         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '授信总额度',
    used_amount          DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已出库欠款',
    frozen_amount        DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '待发货冻结额度',
    available_amount     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '可用额度 = 总额度 - 已出库欠款 - 冻结额度',
    status               VARCHAR(20)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/FROZEN/OVERDUE_LOCKED',
    manual_frozen        TINYINT       NOT NULL DEFAULT 0 COMMENT '人工/风控冻结标记 0/1（不被逾期解封覆盖）',
    overdue_locked       TINYINT       NOT NULL DEFAULT 0 COMMENT '逾期锁定标记 0/1',
    last_overdue_check   DATETIME      NULL COMMENT '最近逾期判定时间',
    version              INT           NOT NULL DEFAULT 0,
    create_time          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by            BIGINT        NULL,
    update_by            BIGINT        NULL,
    deleted              TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_credit_account_no (account_no),
    UNIQUE KEY uk_credit_account_store (store_id),
    KEY idx_credit_account_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店授信账户';

CREATE TABLE biz_credit_bill (
    id                  BIGINT        NOT NULL,
    bill_no             VARCHAR(32)   NOT NULL,
    account_id          BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    bill_month          CHAR(7)       NOT NULL COMMENT '账单归属月 YYYY-MM',
    due_date            DATE          NOT NULL COMMENT '到期日（默认次月 15 号）',
    total_amount        DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    paid_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    unpaid_amount       DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    status              VARCHAR(20)   NOT NULL DEFAULT 'WAIT_REPAYMENT' COMMENT 'WAIT_REPAYMENT/PART_PAID/SETTLED',
    overdue_flag        TINYINT       NOT NULL DEFAULT 0 COMMENT '逾期标记 0/1（DATE_ADD(due_date, grace) < CURDATE()）',
    settled_time        DATETIME      NULL,
    version             INT           NOT NULL DEFAULT 0,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bill_no (bill_no),
    UNIQUE KEY uk_bill_account_month (account_id, bill_month),
    KEY idx_bill_status_due (status, due_date),
    KEY idx_bill_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='月结账单';

CREATE TABLE biz_credit_bill_order (
    id                  BIGINT        NOT NULL,
    bill_id             BIGINT        NOT NULL,
    order_id            BIGINT        NOT NULL,
    order_no            VARCHAR(32)   NULL,
    store_id            BIGINT        NOT NULL,
    amount              DECIMAL(12,2) NOT NULL COMMENT '订单赊销金额',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bill_order_order (order_id),
    KEY idx_bill_order_bill (bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账单-订单关联';

CREATE TABLE biz_credit_ledger (
    id                      BIGINT        NOT NULL,
    account_id              BIGINT        NOT NULL,
    store_id                BIGINT        NOT NULL,
    bill_id                 BIGINT        NULL,
    order_id                BIGINT        NULL,
    repayment_id            BIGINT        NULL,
    biz_type                VARCHAR(32)   NOT NULL COMMENT 'CREDIT_FREEZE/CREDIT_UNFREEZE/CREDIT_SHIP_DEDUCT/CREDIT_REPAY/CREDIT_RETURN_OFFSET/CREDIT_ADJUST',
    change_amount           DECIMAL(12,2) NOT NULL COMMENT '变动金额（正=增加欠款或冻结，负=减少）',
    used_amount_after       DECIMAL(12,2) NULL COMMENT '变动后已出库欠款',
    frozen_amount_after     DECIMAL(12,2) NULL COMMENT '变动后冻结额度',
    available_amount_after  DECIMAL(12,2) NULL COMMENT '变动后可用额度',
    biz_no                  VARCHAR(64)   NULL,
    biz_id                  BIGINT        NULL,
    operator_id             BIGINT        NULL,
    remark                  VARCHAR(255)  NULL,
    idempotent_key          VARCHAR(128)  NOT NULL COMMENT '幂等键（唯一）',
    create_time             DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_credit_ledger_idempotent (idempotent_key),
    KEY idx_credit_ledger_account (account_id, create_time),
    KEY idx_credit_ledger_order (order_id),
    KEY idx_credit_ledger_bill (bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='授信流水账本（只增不删）';

CREATE TABLE biz_credit_repayment (
    id                  BIGINT        NOT NULL,
    repayment_no        VARCHAR(32)   NOT NULL,
    account_id          BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    amount              DECIMAL(12,2) NOT NULL COMMENT '还款金额',
    channel             VARCHAR(24)   NOT NULL COMMENT 'WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP/OFFLINE_TRANSFER',
    status              VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED/CLOSED',
    transaction_id      VARCHAR(64)   NULL COMMENT '第三方交易号',
    receipt_urls        JSON          NULL COMMENT '对公还款凭证',
    allocated_amount    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已冲抵账单金额',
    surplus_amount      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '多还转入预存款/赠品欠款冲抵金额',
    request_no          VARCHAR(64)   NULL COMMENT '客户端幂等请求号',
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：repay:{requestNo}',
    operator_id         BIGINT        NULL COMMENT '财务核销/确认人',
    success_time        DATETIME      NULL,
    remark              VARCHAR(255)  NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_repayment_no (repayment_no),
    UNIQUE KEY uk_repayment_idempotent (idempotent_key),
    KEY idx_repayment_account_status (account_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='赊销还款记录';

CREATE TABLE biz_prepay_account (
    id                  BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    balance             DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '预存款余额',
    total_in            DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '累计入账',
    total_out           DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '累计出账',
    version             INT           NOT NULL DEFAULT 0,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prepay_account_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店预存款账户';

CREATE TABLE biz_prepay_ledger (
    id                  BIGINT        NOT NULL,
    account_id          BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    biz_type            VARCHAR(32)   NOT NULL COMMENT 'RECHARGE/REFUND_OUT/OFFLINE_VERIFY_REFUND/REPAY_DEDUCT/ADJUST',
    change_amount       DECIMAL(12,2) NOT NULL COMMENT '变动金额（正入负出）',
    balance_after       DECIMAL(12,2) NOT NULL COMMENT '变动后余额',
    biz_id              BIGINT        NULL,
    biz_no              VARCHAR(64)   NULL,
    operator_id         BIGINT        NULL,
    remark              VARCHAR(255)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键（唯一）',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prepay_ledger_idempotent (idempotent_key),
    KEY idx_prepay_ledger_account (account_id, create_time),
    KEY idx_prepay_ledger_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='预存款流水账本（只增不删）';

-- ---------------------------------------------------------------------
-- 六、分销、外勤、发票
-- ---------------------------------------------------------------------

CREATE TABLE biz_dist_relation (
    id                  BIGINT        NOT NULL,
    user_id             BIGINT        NOT NULL COMMENT '节点对应账号ID',
    parent_id           BIGINT        NULL COMMENT '父节点ID（根为 NULL）',
    ancestor_path       VARCHAR(512)  NOT NULL DEFAULT '/' COMMENT '从根到父节点的路径，首尾斜杠（根=/；根的子节点=/{rootId}/）',
    depth               INT           NOT NULL DEFAULT 0 COMMENT '树深度（根=0，不限深度）',
    node_type           VARCHAR(24)   NOT NULL DEFAULT 'USER' COMMENT '节点类型：USER/INTERNAL/PROMOTER/STORE',
    status              VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dist_relation_user (user_id),
    KEY idx_dist_relation_parent (parent_id),
    KEY idx_dist_relation_ancestor (ancestor_path(191))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分销/销售组织关系树（不限深度；佣金仅派发 MAX_COMMISSION_LEVEL=2 级）';

CREATE TABLE biz_dist_commission_rule (
    id                  BIGINT        NOT NULL,
    name                VARCHAR(128)  NOT NULL,
    scope               VARCHAR(16)   NOT NULL DEFAULT 'GLOBAL' COMMENT 'GLOBAL 全局默认 / SKU 单品覆盖',
    sku_id              BIGINT        NULL COMMENT '单品覆盖时的 SKU',
    level               TINYINT       NOT NULL COMMENT '佣金层级 1=直推 2=间推（硬上限 2）',
    rule_type           VARCHAR(32)   NOT NULL COMMENT 'FIXED_PER_BOX/FIXED_PER_ORDER/PERCENT_OF_NET_AMOUNT',
    amount              DECIMAL(12,2) NULL COMMENT '固定金额（按箱/按单）',
    rate                DECIMAL(8,4)  NULL COMMENT '百分比（0.0500 = 5%，按实付净额不含运费）',
    clawback_policy     VARCHAR(16)   NULL COMMENT 'PROPORTIONAL/FULL_ORDER（空=跟随全局配置）',
    effective_start     DATETIME      NULL,
    effective_end       DATETIME      NULL,
    priority            INT           NOT NULL DEFAULT 0,
    status              VARCHAR(16)   NOT NULL DEFAULT 'ENABLED',
    remark              VARCHAR(255)  NULL,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT        NULL,
    update_by           BIGINT        NULL,
    deleted             TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_commission_rule_scope (scope, sku_id, level, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='佣金规则';

CREATE TABLE biz_dist_commission_ledger (
    id                  BIGINT        NOT NULL,
    user_id             BIGINT        NOT NULL COMMENT '佣金受益人',
    order_id            BIGINT        NULL COMMENT '订单ID（EARN/REVERSAL 必填，PAYOUT/ADJUST 可空）',
    order_no            VARCHAR(32)   NULL,
    store_id            BIGINT        NULL COMMENT '门店ID（EARN/REVERSAL 必填，PAYOUT/ADJUST 可空）',
    buyer_user_id       BIGINT        NULL COMMENT '下单人（不自购返佣校验）',
    level               TINYINT       NULL COMMENT '佣金层级 1/2（EARN/REVERSAL 必填，PAYOUT/ADJUST 可空；硬上限 MAX_COMMISSION_LEVEL=2）',
    entry_type          VARCHAR(16)   NOT NULL DEFAULT 'EARN' COMMENT 'EARN 正数佣金 / REVERSAL 负数冲销 / PAYOUT 负数提现打款支出 / ADJUST 人工调整',
    rule_id             BIGINT        NULL,
    rule_type           VARCHAR(32)   NULL COMMENT '规则类型快照',
    rule_snapshot       JSON          NULL COMMENT '规则快照',
    base_amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '计佣基数（实付净额或箱数基数）',
    commission_amount   DECIMAL(12,2) NOT NULL COMMENT '佣金金额（正=佣金收入，负=冲销/提现支出）',
    clawback_policy     VARCHAR(16)   NOT NULL DEFAULT 'PROPORTIONAL' COMMENT '下单快照扣回策略 PROPORTIONAL/FULL_ORDER',
    status              VARCHAR(20)   NOT NULL COMMENT 'WAIT_REPAYMENT/WAIT_AFTER_SALE/AVAILABLE/LOCKED_CLAWBACK/WITHDRAWN/INVALID/REVERSAL/PAID',
    after_sale_expire_at DATETIME     NULL COMMENT '售后期满时间（过此后可解锁；EARN/REVERSAL 必填）',
    related_ledger_id   BIGINT        NULL COMMENT '冲销关联的原流水ID',
    return_id           BIGINT        NULL COMMENT '退货单ID',
    withdraw_id         BIGINT        NULL COMMENT '提现申请ID（PAYOUT 流水必填）',
    available_time      DATETIME      NULL COMMENT '解锁为可提现时间',
    remark              VARCHAR(255)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键（唯一）',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_commission_ledger_idempotent (idempotent_key),
    KEY idx_commission_ledger_user_status (user_id, status),
    KEY idx_commission_ledger_order (order_id),
    KEY idx_commission_ledger_withdraw (withdraw_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='佣金流水账本（只增不删；正数 EARN 行不改写金额，提现/冲销以负数流水记账）';

CREATE TABLE biz_commission_account (
    id                      BIGINT        NOT NULL,
    user_id                 BIGINT        NOT NULL COMMENT '佣金受益人（每用户唯一）',
    available_balance       DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '可提现余额（允许为负：已解锁/已打款后退货冲销形成的挂账追偿，从未来可提现佣金抵扣）',
    frozen_withdraw_amount  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '提现审核中冻结金额',
    total_withdrawn         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '累计已打款金额',
    version                 INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    create_time             DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_commission_account_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='佣金账户汇总（可提现余额/提现冻结/累计打款，所有变更须事务内行锁）';

CREATE TABLE biz_commission_withdraw (
    id                  BIGINT        NOT NULL,
    withdraw_no         VARCHAR(32)   NOT NULL,
    user_id             BIGINT        NOT NULL,
    amount              DECIMAL(12,2) NOT NULL COMMENT '申请提现金额',
    bank_account_name   VARCHAR(64)   NULL COMMENT '收款户名',
    bank_name           VARCHAR(64)   NULL COMMENT '开户行',
    bank_card_no        VARCHAR(64)   NULL COMMENT '银行卡号（应用层加密存储）',
    ledger_ids          JSON          NULL COMMENT '本次核销的佣金流水ID清单',
    status              VARCHAR(20)   NOT NULL DEFAULT 'PENDING_REVIEW' COMMENT 'PENDING_REVIEW/APPROVED/PAID/REJECTED/CANCELLED',
    request_no          VARCHAR(64)   NULL COMMENT '客户端幂等请求号',
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：withdraw:{userId}:{requestNo}',
    review_by           BIGINT        NULL,
    review_time         DATETIME      NULL,
    review_remark       VARCHAR(255)  NULL,
    paid_by             BIGINT        NULL,
    paid_time           DATETIME      NULL,
    receipt_url         VARCHAR(255)  NULL COMMENT '打款回单凭证',
    version             INT           NOT NULL DEFAULT 0,
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_withdraw_no (withdraw_no),
    UNIQUE KEY uk_withdraw_idempotent (idempotent_key),
    KEY idx_withdraw_user_status (user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='佣金提现申请';

CREATE TABLE biz_visit_log (
    id                  BIGINT        NOT NULL,
    salesman_id         BIGINT        NOT NULL COMMENT '拜访业务员',
    store_id            BIGINT        NOT NULL COMMENT '拜访门店',
    punch_time          DATETIME      NOT NULL COMMENT '打卡时间（后端服务器时间）',
    lng                 DECIMAL(10,6) NOT NULL COMMENT '打卡经度（gcj02）',
    lat                 DECIMAL(10,6) NOT NULL COMMENT '打卡纬度（gcj02）',
    coordinate_system   VARCHAR(10)   NOT NULL DEFAULT 'gcj02',
    coordinate_source   VARCHAR(10)   NOT NULL DEFAULT 'GPS' COMMENT 'GPS 原生定位 / MANUAL 小程序手动选点降级',
    store_lng           DECIMAL(10,6) NULL COMMENT '门店建档经度（gcj02）',
    store_lat           DECIMAL(10,6) NULL COMMENT '门店建档纬度（gcj02）',
    distance_m          INT           NULL COMMENT 'Haversine 距离（米）',
    threshold_m         INT           NULL COMMENT '本次阈值（米）',
    status              VARCHAR(20)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/PENDING_REVIEW/APPROVED/REJECTED',
    abnormal_remark     VARCHAR(500)  NULL COMMENT '超距异常说明',
    audit_by            BIGINT        NULL,
    audit_time          DATETIME      NULL,
    audit_remark        VARCHAR(255)  NULL,
    photo_url           VARCHAR(255)  NOT NULL COMMENT '后端加水印后照片',
    original_photo_url  VARCHAR(255)  NULL COMMENT '原始照片',
    watermarked_at      DATETIME      NULL COMMENT '水印合成时间（后端时间）',
    degraded_flag       TINYINT       NOT NULL DEFAULT 0 COMMENT '是否降级打卡 0/1',
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：visit:{salesmanId}:{storeId}:{punchDate}',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_visit_idempotent (idempotent_key),
    KEY idx_visit_salesman_time (salesman_id, punch_time),
    KEY idx_visit_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='拜访打卡记录';

CREATE TABLE biz_invoice_title (
    id                  BIGINT       NOT NULL,
    user_id             BIGINT       NOT NULL COMMENT '归属用户',
    store_id            BIGINT       NULL COMMENT '归属门店',
    title_type          VARCHAR(16)  NOT NULL DEFAULT 'ENTERPRISE' COMMENT 'ENTERPRISE 企业 / PERSONAL 个人',
    title_name          VARCHAR(128) NOT NULL COMMENT '发票抬头名称',
    tax_no              VARCHAR(32)  NULL COMMENT '纳税人识别号',
    bank_name           VARCHAR(64)  NULL,
    bank_account        VARCHAR(64)  NULL,
    address             VARCHAR(255) NULL,
    phone               VARCHAR(32)  NULL,
    email               VARCHAR(128) NULL COMMENT '接收电子发票邮箱',
    is_default          TINYINT      NOT NULL DEFAULT 0,
    status              TINYINT      NOT NULL DEFAULT 1,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    create_by           BIGINT       NULL,
    update_by           BIGINT       NULL,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_invoice_title_user (user_id),
    KEY idx_invoice_title_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发票抬头';

CREATE TABLE biz_invoice_request (
    id                  BIGINT        NOT NULL,
    request_no          VARCHAR(32)   NOT NULL,
    user_id             BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL,
    title_id            BIGINT        NOT NULL,
    order_ids           JSON          NOT NULL COMMENT '勾选订单ID列表',
    total_amount        DECIMAL(12,2) NOT NULL COMMENT '开票总金额',
    invoice_type        VARCHAR(16)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL 电子普票 / SPECIAL 专票',
    status              VARCHAR(16)   NOT NULL DEFAULT 'SUBMITTED' COMMENT 'SUBMITTED/PROCESSING/ISSUED/REJECTED',
    invoice_no          VARCHAR(64)   NULL COMMENT '发票号码',
    invoice_pdf_url     VARCHAR(255)  NULL COMMENT '电子发票 PDF',
    handle_by           BIGINT        NULL,
    handle_time         DATETIME      NULL,
    remark              VARCHAR(255)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：invoice:{requestNo}',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invoice_request_no (request_no),
    UNIQUE KEY uk_invoice_request_idempotent (idempotent_key),
    KEY idx_invoice_request_store_status (store_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请';

-- ---------------------------------------------------------------------
-- 七、初始化基础数据（仅角色与系统配置；不插入任何测试订单/用户垃圾数据）
-- ---------------------------------------------------------------------

INSERT INTO sys_role (id, code, name, sort, status, remark) VALUES
(1, 'SUPER_ADMIN',   '超级管理员', 1, 1, '全部权限'),
(2, 'ADMIN',         '后台管理员', 2, 1, '基础资料、门店审核、代下单、改派'),
(3, 'FINANCE',       '财务',       3, 1, '对公核销、还款确认、佣金打款审批、开票'),
(4, 'WAREHOUSE',     '仓库',       4, 1, '配货、出库、送货单、退货入库'),
(5, 'SALES_MANAGER', '销售经理',   5, 1, '归属分配、离职交接、拜访审核'),
(6, 'SALESMAN',      '业务员',     6, 1, '代下单、拜访打卡'),
(7, 'PROMOTER',      '推广员',     7, 1, '二级分销推广（佣金受益人）'),
(8, 'STORE_OWNER',   '门店老板',   8, 1, '门店主账号 OWNER'),
(9, 'STORE_STAFF',   '门店店员',   9, 1, '门店子账号 STAFF');

INSERT INTO sys_config (id, config_key, config_value, description, editable) VALUES
(1, 'MAX_COMMISSION_LEVEL',        '2',             '佣金派发层级硬上限（组织关系树不限深度；代码硬约束 <= 2）', 0),
(2, 'auto_receive_days',           '15',            '发货后自动确认收货天数', 1),
(3, 'customer_public_sea_days',    '90',            '绑定门店无复购自动掉入公海天数', 1),
(4, 'repay_day_of_month',          '15',            '月结账单次月固定结算日（日）', 1),
(5, 'bill_cutoff_basis',           'SHIPPED_AT',    '账单归属月份切账基准：SHIPPED_AT / RECEIVED_AT', 1),
(6, 'commission_clawback_policy',  'PROPORTIONAL',  '退货佣金扣回策略：PROPORTIONAL 按比例 / FULL_ORDER 整单全扣', 1),
(7, 'credit_grace_days',           '3',             '账单逾期宽限期（天）；DATE_ADD(due_date, INTERVAL grace_days DAY) < CURDATE() 判定逾期', 1),
(8, 'visit_distance_threshold_m',  '500',           '拜访打卡允许距离阈值（米）', 1),
(9, 'assisted_order_lock_hours',   '24',            '业务员代下单（模式A）库存锁定有效期（小时）', 1);
