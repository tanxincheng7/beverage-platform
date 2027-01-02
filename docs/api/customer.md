# docs/api/customer.md — customer 门店域滚动接口契约（Sprint 1 / Task 1.1）

> 状态：滚动契约（Sprint 1 Task 1.1，2026-12-30）。字段名以 `V1__init.sql` + `V2__s1_customer_extension.sql` 为准。
> 通用约定：请求/响应 UTF-8 JSON；响应统一 `ApiResult<T>`：`{ "code": "0", "message": "OK", "data": ..., "timestamp": "yyyy-MM-dd HH:mm:ss" }`，失败时 `code` 为错误码、HTTP 状态码取错误码中段（见 `docs/03-ENUMS-AND-ERRORS.md` §3）。
> 鉴权：除登录/白名单外，`/api/**` 需请求头 `satoken: <tokenValue>`；注解鉴权由 `SaInterceptor` 统一执行。

## 0. 本次依赖的 V2 增量（仅追加，不改 V1）

| 变更 | 说明 |
|---|---|
| `sys_user.sales_region_code VARCHAR(64) NULL` | 业务员负责区域编码，逗号分隔省/市编码（如 `330000,330100`）；`*` 表示全国；**空 = 无任何区域覆盖** |
| `biz_store_member.permissions VARCHAR(255) NOT NULL DEFAULT ''` | `STAFF` 权限位，逗号分隔枚举 `StoreStaffPermission`：`ORDER_VIEW`、`ORDER_PLACE` |
| `biz_customer_audit_log` 表 | 客户域操作审计（`RECLAIM_PUBLIC_SEA` / `STORE_AUDIT` / `ASSIGN_SALESMAN` / `MEMBER_ADD` / `MEMBER_UPDATE`） |
| `biz_store` 索引 `idx_store_salesman_bind_time (salesman_id, bind_time)` | 公海回收扫描加速 |

**区域覆盖判定（`sales_region_code`）**：按逗号拆分后，若包含 `*`、或任一 token 等于门店 `province_code`、或等于门店 `city_code` → 覆盖；否则不覆盖（抛 `STORE_409_002`）。离职交接（`handover`）允许豁免区域校验，但必须在 `biz_handover_log.snapshot` 中记录 `"regionBypass": true`。
**V1 字段对应**：归属业务员=`biz_store.salesman_id`；绑定时间=`biz_store.bind_time`；最近下单时间=`biz_store.last_order_at`。

## 1. 门店鉴权上下文（module `auth`）

### 1.1 `POST /api/v1/auth/switch-store`
- 鉴权：登录即可（`SaInterceptor` 全局登录校验）。
- 请求体：
  ```json
  { "storeId": 9201 }
  ```
- 行为：查询 `biz_store_member`（`user_id = 当前登录用户` 且 `store_id = storeId` 且 `status = 'ENABLED'`）；存在则写入 Sa-Token Session 属性 `currentStoreId` 并返回最新 `StoreContext`。
- 响应 `data`（`StoreContext`）：
  ```json
  {
    "userId": 9101,
    "currentStoreId": 9201,
    "memberRole": "OWNER",
    "storeAuthStatus": "APPROVED",
    "canConfirmCredit": true,
    "canViewBill": true
  }
  ```
  - `canConfirmCredit` / `canViewBill` 仅 `memberRole = OWNER` 时为 `true`（`STAFF` 恒为 `false`）。
- 错误码：`AUTH_401_001` 未登录；`AUTH_403_003` 非本店启用成员（含成员被禁用 / 不存在）；`COMMON_400_001` 参数缺失。**请求体中除 `storeId` 外的任何角色字段均被忽略，角色一律来自数据库。**

### 1.2 `GET /api/v1/auth/store-context`
- 鉴权：登录即可。
- 行为：优先读取 Session 的 `currentStoreId` 对应的启用成员关系；若不存在（首次登录 / 被禁用）则回退到该用户 `is_default=1` 的启用成员门店，否则最早一条启用成员门店，并回写 Session。
- 响应 `data`：同 `StoreContext`。
- 错误码：`AUTH_401_001`；`AUTH_403_003`（无任何启用成员关系）。

### 1.2.1 `GET /api/v1/auth/me`（Sprint 3 管理后台补充）
- 鉴权：登录即可（`SaInterceptor` 全局登录校验，未登录 `401 AUTH_401_001`）。
- 响应 `data`（`MeVo`）：`{ "userId": 9001, "nickname": "...", "roles": ["SUPER_ADMIN", "ADMIN"] }`；`roles` 实时取自 `sys_user_role`/`sys_role`（与 Sa-Token `StpInterface.getRoleList` 一致）；管理后台用于登录后拉取当前用户角色并按角色过滤侧边栏菜单与路由守卫。

### 1.2.2 `POST /api/v1/auth/delete-account`（账号自助注销，Sprint 3 移动端支持）
- 鉴权：登录即可（只能注销当前登录账号本身，请求体不接受任何 userId/targetUserId 字段，防误删/越权删他人）。
- 请求体：`{ "confirmText": "DELETE" }`（必填且必须精确等于 `DELETE`（去首尾空白后），否则 `400 COMMON_400_001`）。
- 前置阻断（任一命中返回 `409 COMMON_409_001`，账号不变、登录态保持）：
  1. 当前用户为任一启用门店成员 `OWNER`（`biz_store_member.member_role=OWNER AND status=ENABLED`、`biz_store.deleted=0 AND status='ACTIVE'`），且该门店存在未结清赊销账单（`biz_credit_bill.status IN ('WAIT_REPAYMENT','PART_PAID')` 且未删除）；
  2. 上述门店存在未完结订单（`biz_order.status IN ('WAIT_PAY','WAIT_OWNER_CONFIRM','PAID_WAIT_PICK','PICKING','SHIPPED','REFUNDING')`）；
  3. 上述门店存在在途售后单（`biz_return_order.status IN ('PENDING','APPROVED','GOODS_RECEIVED')`）；
  4. 当前用户 `biz_commission_account.available_balance < 0`（负数待追偿）；
  5. 当前用户存在 `PENDING_REVIEW` 提现申请（`biz_commission_withdraw`）。
- 单事务注销（V12 新增 `sys_user.deleted_at` 列，V1~V11 未改动）：
  - `sys_user`：`status='DELETED'`、`deleted_at=NOW()`、`phone` 匿名化为 `DEL` + `Long.toString(id, 36).toUpperCase()`（最长 16 ≤ `VARCHAR(20)`，释放手机号唯一键）、`password_hash=''`、`wechat_unionid/wechat_openid_mp/wechat_openid_app=NULL`；
  - `biz_store_member`：该用户所有 `ENABLED` 成员关系置 `DISABLED`（不物理删除）；
  - 历史订单、订单明细、授信/佣金/预存账本、售后单等业务数据一律保留不删除；
  - 数据库事务提交后调用 `StpUtil.logout(userId)` 使该账号所有旧 token 立即失效（旧 token 后续请求返回 `401 AUTH_401_001`）；注销后原手机号无法再登录。
- 响应 `data`：空（`ApiResult<Void>`）。

### 1.2.3 `POST /api/v1/auth/login/wechat`（微信一键登录占位，fail-closed，Sprint 3 移动端支持）
- 鉴权：免登录（已从 Sa-Token 登录拦截排除）。
- 请求体：`{ "clientType": "MINI|APP", "code": "...", "bindPhone": "..." }`；`clientType` 仅允许 `MINI` / `APP`（否则 `400 COMMON_400_001`），`code` 必填 ≤128，`bindPhone` 可选 ≤20。
- 配置：`wechat.auth.enabled`（环境变量 `WECHAT_AUTH_ENABLED`，默认 `false`）。
  - 未启用（默认）→ `400 COMMON_400_003`，message「微信一键登录暂未开通，请使用手机号登录」；
  - 即使配置为 `true`，在未接入企业 AppID/Secret 与真实 `code2session` 交换前仍保持 fail-closed（`400 COMMON_400_003`），**绝不伪造 openid/unionid、绝不签发 token**；不硬编码任何真实 Secret。

### 1.3 门店成员注解（供各业务模块 Controller 使用）
- `@RequireStoreMember`：要求当前请求存在可用门店上下文（启用成员关系），否则抛 `AUTH_403_003`。
- `@RequireStoreOwner`：在 `@RequireStoreMember` 基础上要求 `memberRole = OWNER`，否则抛 `AUTH_403_002`。
- 二者可标注在类或方法上（方法优先）；解析出的 `StoreContext` 放入请求级 `StoreContextHolder`，请求结束自动清理。

### 1.4 防扒价公共判定（common 层，供后续 `product` 模块复用）
- `common.policy.WholesalePricePolicy.canViewWholesalePrice(storeAuthStatus)`：仅 `APPROVED` 返回 `true`；`PENDING` / `REJECTED` 及其他值一律 `false`。
- 门店详情响应中的 `wholesalePriceVisible` 字段即由此判定输出；`product` 模块可直接依赖 `common` 复用，无需依赖 `auth` 内部实现。

## 2. 门店入驻、查询与认证审核（module `customer`）

### 2.1 `POST /api/v1/customer/stores/apply`
- 鉴权：登录即可；提交人自动成为该门店 `OWNER` 成员（`biz_store_member.member_role = OWNER, status = ENABLED`），首次门店 `is_default = 1`。
- 请求体（`StoreApplyRequest`）：
  ```json
  {
    "storeName": "宁波江北便利店",
    "contactName": "张三",
    "contactPhone": "13900009101",
    "provinceCode": "330000",
    "provinceName": "浙江省",
    "cityCode": "330200",
    "cityName": "宁波市",
    "districtCode": "330205",
    "districtName": "江北区",
    "address": "江北区人民路 1 号",
    "lng": 121.550000,
    "lat": 29.880000,
    "coordinateSystem": "gcj02",
    "storefrontUrl": "oss://storefront/placeholder.jpg",
    "licenseUrl": "oss://license/placeholder.jpg"
  }
  ```
  - `storeName`、`contactPhone`、`provinceCode`、`cityCode`、`address`、`lng`、`lat` 必填；`lng ∈ [-180,180]`、`lat ∈ [-90,90]`（`BigDecimal`，服务端 `DECIMAL(10,6)` 落库）。
  - `coordinateSystem` 缺省按 `gcj02` 强制落库；若显式传入非 `gcj02` 值 → `STORE_422_002`。
  - 服务端生成 `store_no = "ST" + id`；`auth_status = PENDING`、`auth_submit_time = 当前服务器时间`、`salesman_id = NULL`（公海）、`status = ACTIVE`。
- 响应 `data`：`StoreDetailVo`。
- 错误码：`COMMON_400_001` 参数校验失败；`STORE_422_002` 坐标非法。

### 2.2 `GET /api/v1/customer/stores/{storeId}`
- 鉴权：登录即可，服务端按归属校验：
  1. 拥有后台管理角色 `SUPER_ADMIN` / `ADMIN` / `SALES_MANAGER` → 允许；
  2. 当前用户是该店 `ENABLED` 成员（`OWNER` / `STAFF`）→ 允许；
  3. 当前用户是该店归属业务员（`biz_store.salesman_id = 当前用户`）→ 允许；
  4. 其余一律 `403 STORE_403_001`（**防 IDOR：不信任路径/请求体中的 `storeId` 归属，每次按登录上下文重查**）。
- 响应 `data`：`StoreDetailVo`：
  ```json
  {
    "id": 9201, "storeNo": "ST...", "storeName": "...", "ownerUserId": 9101,
    "contactName": "...", "contactPhone": "...",
    "provinceCode": "330000", "provinceName": "...", "cityCode": "330200", "cityName": "...",
    "districtCode": "...", "districtName": "...", "address": "...",
    "lng": "121.550000", "lat": "29.880000", "coordinateSystem": "gcj02",
    "authStatus": "PENDING", "authRemark": null, "authTime": null,
    "licenseUrl": "...", "storefrontUrl": "...",
    "customerLevel": "STANDARD", "salesmanId": null, "bindTime": null, "lastOrderAt": null,
    "status": "ACTIVE", "remark": null, "createTime": "2026-12-30 10:00:00", "updateTime": "2026-12-30 10:00:00",
    "wholesalePriceVisible": false
  }
  ```
- 错误码：`STORE_404_001` 门店不存在；`STORE_403_001` 无权查看。

### 2.3 `PUT /api/v1/customer/stores/{storeId}`（更新门店资料）
- 鉴权：`@RequireStoreOwner`；服务层按路径 `storeId` 再次校验当前用户是该店启用 `OWNER`：非成员/禁用 `AUTH_403_003`，`STAFF` `AUTH_403_002`；**防 IDOR：请求体不接受也不信任 `storeId` / `ownerUserId` / `authStatus` 等归属字段（伪造 `storeId` 被忽略，仅更新路径门店）**。
- 请求体（`StoreUpdateRequest`，字段均可选但至少传一项，缺省保持不变）：
  ```json
  { "storeName": "宁波江北便利店(新)", "contactName": "张三", "contactPhone": "13900009101", "address": "新地址", "storefrontUrl": "...", "licenseUrl": "..." }
  ```
- 响应 `data`：`StoreDetailVo`。
- 错误码：`AUTH_403_002`、`AUTH_403_003`、`COMMON_400_001`（空请求或必填值被清空）、`STORE_404_001`。

### 2.4 `GET /api/v1/customer/my/stores`
- 鉴权：登录即可。
- 响应 `data`：当前用户关联的全部门店成员关系列表（按 `is_default DESC, id ASC`）：
  ```json
  [{ "storeId": 9201, "storeNo": "ST...", "storeName": "...", "memberRole": "OWNER",
     "memberStatus": "ENABLED", "isDefault": true, "authStatus": "PENDING",
     "provinceCode": "330000", "cityCode": "330200", "salesmanId": null }]
  ```

## 3. 主子账号管理（仅本店 `OWNER`）

> 下列接口均带 `@RequireStoreOwner`，且服务层再次按路径 `storeId` 校验当前用户是该店 `OWNER`：
> 无成员关系/成员被禁用 → `AUTH_403_003`；是 `STAFF` → `AUTH_403_002`。

### 3.1 `GET /api/v1/customer/stores/{storeId}/members`
- 响应 `data`：`MemberVo[]`：
  ```json
  [{ "id": 9301, "storeId": 9201, "userId": 9102, "phone": "13900009102", "nickname": "店员小王",
     "memberRole": "STAFF", "permissions": ["ORDER_VIEW"], "status": "ENABLED", "isDefault": false,
     "createTime": "2026-12-30 10:00:00" }]
  ```

### 3.2 `POST /api/v1/customer/stores/{storeId}/members`（新增/绑定 STAFF 手机号）
- 请求体：`{ "phone": "13900009102", "permissions": ["ORDER_VIEW", "ORDER_PLACE"] }`（`permissions` 可省略，默认空数组）。
- 行为：按手机号查找 `ENABLED` 的 `sys_user` → 不存在 `STORE_404_002`；已是本店成员（任意状态）→ `STORE_409_005`；插入 `biz_store_member`（`member_role = STAFF`、`status = ENABLED`、`is_default = 0`），写 `biz_customer_audit_log(MEMBER_ADD)`。
- 响应 `data`：`MemberVo`。
- 错误码：`AUTH_403_002`、`AUTH_403_003`、`STORE_404_002`、`STORE_409_005`、`STORE_422_003`（权限位不在 `StoreStaffPermission` 枚举内）。

### 3.3 `PUT /api/v1/customer/stores/{storeId}/members/{memberId}`（启用/禁用与权限位）
- 请求体：`{ "status": "DISABLED", "permissions": ["ORDER_VIEW"] }`（两字段均可选，至少一个）。
- 行为：仅允许修改 `member_role = STAFF` 的成员：`OWNER` 成员 → `STORE_409_006`；校验 `status ∈ {ENABLED, DISABLED}` 否则 `STORE_422_004`；条件 `UPDATE ... WHERE id = ? AND store_id = ? AND member_role = 'STAFF'` 且影响行数 == 1；写 `biz_customer_audit_log(MEMBER_UPDATE)`。禁用后该成员再调 `switch-store` / `@RequireStoreMember` 立即失效（`AUTH_403_003`）。
- 错误码：`AUTH_403_002`、`AUTH_403_003`、`STORE_404_003`、`STORE_409_006`、`STORE_422_003`、`STORE_422_004`。

## 4. 业务员归属绑定与公海回收

### 4.1 `POST /api/v1/customer/stores/{storeId}/claim`（业务员认领公海门店）
- 鉴权：登录 + 当前用户须具备角色 `SALESMAN`（否则 `AUTH_403_001`）。
- 行为：
  1. 门店不存在 → `STORE_404_001`；已被归属（`salesman_id IS NOT NULL`）→ `STORE_409_004`；
  2. 校验当前业务员 `sys_user.sales_region_code` 覆盖门店 `province_code` 或 `city_code`（规则见 §0），不覆盖/未配置 → `STORE_409_002`；
  3. CAS 更新：`UPDATE biz_store SET salesman_id = ?, bind_time = ?, update_by = ? WHERE id = ? AND salesman_id IS NULL AND deleted = 0`，影响行数必须 == 1（并发被抢 → `STORE_409_004`）；
  4. 写 `biz_customer_audit_log(ASSIGN_SALESMAN, detail = {"claimType":"CLAIM","salesmanId":...})`。
- 响应 `data`：`StoreDetailVo`。
- 错误码：`AUTH_403_001`、`STORE_404_001`、`STORE_409_002`、`STORE_409_004`。

### 4.2 后台分配归属 `POST /api/v1/admin/customers/stores/{storeId}/assign-salesman`
- 鉴权：`@SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = OR)`。
- 请求体：`{ "salesmanId": 9110 }`。
- 行为：目标用户须存在且 `status = ENABLED` 且具备 `SALESMAN` 角色（否则 `STORE_404_002`）；门店须存在（`STORE_404_001`）且仍在公海（`salesman_id IS NOT NULL` → `STORE_409_004`）；同样校验目标业务员 `sales_region_code` 覆盖门店省市（不覆盖 → `STORE_409_002`）；CAS 更新与审计同 §4.1（`claimType = "ASSIGN"`）。
- 响应 `data`：`StoreDetailVo`。

### 4.2.1 `GET /api/v1/admin/customers/salesmen`（业务员下拉目录，只读）

- 角色：`SUPER_ADMIN` / `ADMIN` / `SALES_MANAGER`（其他角色 403 `AUTH_403_001`）。
- 口径：`sys_user` 中 `status='ENABLED' AND deleted=0` 且具备启用角色 `SALESMAN`（`sys_user_role` join `sys_role.code='SALESMAN' AND status=1 AND deleted=0`）的用户；V1~V11 不存在 `sys_user.is_salesman` 列，业务员身份以角色表为准（与分配归属校验口径一致），区域取 `sys_user.sales_region_code`。
- 响应 `data`：`List<SalesmanOptionVo>` = `[{ "userId": 9110, "nickname": "张三", "salesRegionCode": "330000,330100", "phoneMasked": "138****5678" }]`，按 `userId ASC`，手机号脱敏，不返回明文手机号。

### 4.3 `CustomerPublicSeaService#reclaimExpiredStores(LocalDateTime now)`（供 `job` 模块定时调用，本任务不暴露 HTTP）
- 规则：读取 `sys_config.customer_public_sea_days`（缺省 90）→ `cutoff = now.minusDays(days)`；
- 候选条件（**仅 V1 既有列**）：`deleted = 0 AND salesman_id IS NOT NULL AND ((last_order_at IS NOT NULL AND last_order_at < cutoff) OR (last_order_at IS NULL AND bind_time IS NOT NULL AND bind_time < cutoff))`；
- 对每条候选执行条件 `UPDATE biz_store SET salesman_id = NULL, bind_time = NULL, update_by = 0 WHERE id = ? AND salesman_id = ? AND deleted = 0 AND (<同候选条件>)`，影响行数 == 1 才计为回收成功，并写 `biz_customer_audit_log(RECLAIM_PUBLIC_SEA, store_id, target_user_id = 原业务员, detail = {"cutoff":"...","days":90})`；
- 返回本次实际回收门店数；整体 `@Transactional`。

## 5. 后台门店管理与离职一键交接

### 5.1 `GET /api/v1/admin/customers/stores?authStatus=&keyword=&salesmanId=`
- 鉴权：`@SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = OR)`。
- 查询参数均可选：`authStatus`（`PENDING/APPROVED/REJECTED`）、`keyword`（门店名称/编号模糊）、`salesmanId`。
- 响应 `data`：`StoreDetailVo[]`（按 `id DESC`）。

### 5.2 `GET /api/v1/admin/customers/stores/{storeId}`
- 鉴权：同上三个角色；响应 `StoreDetailVo`；`STORE_404_001`。

### 5.3 `POST /api/v1/admin/customers/stores/{storeId}/audit`
- 鉴权：`@SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = OR)`。
- 请求体：`{ "decision": "APPROVED", "remark": "资料齐全" }`（`decision ∈ {APPROVED, REJECTED}`，否则 `COMMON_400_001`）。
- 行为：仅 `auth_status = PENDING` 可审核，否则 `STORE_409_003`；条件 `UPDATE biz_store SET auth_status = ?, auth_time = NOW(), auth_by = ?, auth_remark = ? WHERE id = ? AND auth_status = 'PENDING' AND deleted = 0` 影响行数 == 1；写 `biz_customer_audit_log(STORE_AUDIT)`。
- 响应 `data`：`StoreDetailVo`（审核通过后 `wholesalePriceVisible = true`）。

### 5.4 `POST /api/v1/admin/customers/handover`（离职一键交接 · 门店域）
- 鉴权：`@SaCheckRole(value = {"SUPER_ADMIN", "SALES_MANAGER"}, mode = OR)`，其他角色 `403 AUTH_403_001`。
- 请求体：
  ```json
  { "fromSalesmanId": 9110, "toSalesmanId": 9111, "storeIds": [9201, 9202], "mode": "PARTIAL_STORE_TRANSFER", "remark": "离职交接" }
  ```
  - `mode`（`HandoverMode`，可选）：`RESIGNATION`（整人离职：允许迁移组织子树并停用离职节点）或 `PARTIAL_STORE_TRANSFER`（部分门店划转：仅迁移门店归属，严禁改组织树/停用节点）；传入非空 `storeIds` 且未显式声明 `RESIGNATION` 时一律按 `PARTIAL_STORE_TRANSFER` 处理；显式 `RESIGNATION` 但仍留有未划转门店时整体回滚并抛 `422 STORE_422_001`；`PARTIAL_STORE_TRANSFER` 不执行 `dist` 离职迁移钩子（不改 `biz_dist_relation`、不停用业务员）。
  - `fromSalesmanId`、`toSalesmanId` 必填且不能相同（否则 `STORE_422_001`）；
  - `storeIds` 省略/空数组表示交接 `fromSalesmanId` 名下**全部**门店（无 `mode` 时归为 `RESIGNATION`）；传值时逐店校验当前归属必须为 `fromSalesmanId`，否则整体回滚并抛 `STORE_422_001`；无可迁移门店 → `STORE_422_001`；
  - 目标业务员须存在、`ENABLED` 且具备 `SALESMAN` 角色，否则 `STORE_404_002`；
  - **交接豁免跨区域校验**，但 `biz_handover_log.snapshot` 必须记录 `"regionBypass": true`；
  - 单事务内：逐店条件更新 `UPDATE biz_store SET salesman_id = toSalesmanId, bind_time = NOW(), update_by = operatorId WHERE id = ? AND salesman_id = fromSalesmanId AND deleted = 0`（每条影响行数必须 == 1，否则回滚抛 `STORE_422_001`）；写 `biz_handover_log`（`biz_type = STORE`、`from_user_id`、`to_user_id`、`operator_id`、`transfer_count`、`biz_ids`、`snapshot`）；随后按序调用全部 `HandoverDomainHook` Spring Bean 扩展点（`common.spi.HandoverDomainHook`，Sprint 2 由 `order/credit/dist` 模块实现代下单/佣金/欠单迁移，当前无实现则空列表跳过，**吞异常行为禁止**，任一钩子抛错整体回滚）。
- 响应 `data`：`{ "handoverLogId": 9401, "transferCount": 2 }`。
- 错误码：`AUTH_403_001`、`STORE_404_002`、`STORE_422_001`。

## 6. 日志与隐私
- 手机号在应用日志中必须脱敏（`MaskUtils.maskPhone`，如 `139****9102`）；密码哈希、令牌、密钥一律禁止打印；`MemberVo.phone` 仅返回给本店 `OWNER` 管理接口。
