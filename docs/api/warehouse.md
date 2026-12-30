# docs/api/warehouse.md — warehouse 仓储域滚动接口契约（Sprint 1 / Task 1.3）

> 状态：滚动契约（Sprint 1 Task 1.3，2026-12-30）。表名/列名以 `V1__init.sql` 为准；**本任务未新增 V3 迁移**（V1 既有列已覆盖：`biz_warehouse_stock.scrap_qty` 即报损隔离库存 `damaged_stock`；`biz_stock_log.idempotent_key` 已有 `UNIQUE KEY uk_stock_log_idempotent`；调拨明细在 `biz_stock_transfer.items` JSON）。`V1__init.sql` / `V2__s1_customer_extension.sql` 均未改动。
> 通用约定：`ApiResult<T>`、`BigDecimal` 输出为 JSON 字符串（`setScale(2, HALF_UP)`）、`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；请求头 `satoken`。
> 权限约定（角色隔离，全局数据范围，一期不做仓管绑定仓库的数据级隔离）：
> - **仓库档案 / 覆盖区域 / 运费模板写操作**：仅 `SUPER_ADMIN`、`ADMIN`（`@SaCheckRole`）。
> - **仓库档案 / 覆盖 / 运费模板读操作、库存查询/流水、入库、盘点调整、调拨全流程**：`SUPER_ADMIN`、`ADMIN`、`WAREHOUSE`。
> - 其他角色（如纯门店老板/业务员）调用上述后台接口一律 `403 AUTH_403_001`。
> 跨模块依赖：warehouse 仅依赖 `common` 与 `product.facade`（新增最小只读接口 `ProductSkuQueryFacade.requireSkuExists(skuId)`），不引用 product 内部 mapper/entity。

## 1. 对外 Facade（`warehouse.facade`，供 order / return / job 等调用）

### 1.1 `WarehouseFacade`
- `WarehouseInfo matchWarehouse(String provinceCode, String cityCode)`：默认选仓规则：
  1. 覆盖区域**市级精确匹配**（`province_code = ? AND city_code = ?`，`status=1`）且仓库 `status=ENABLED` 且未删除：按 `coverage.priority DESC, coverage.id ASC` 取第一个；
  2. 否则**省级通配**（`province_code = ? AND city_code = ''`）：同上排序；
  3. 否则**兜底默认总厂仓**（`is_default = 1 AND status = ENABLED` 且未删除，按 `sort ASC, id ASC` 取第一个）；
  4. 仍无 → `409 WAREHOUSE_409_001`。
  - `WarehouseInfo(warehouseId, warehouseNo, name, type, status)`（`status` 为 `biz_warehouse.status`：`ENABLED`/`DISABLED`，供调用方校验目标仓是否启用；`getWarehouse` 仅校验存在性，不因停用抛错）。
- `WarehouseInfo getWarehouse(Long warehouseId)`：不存在/已删除抛 `404 WAREHOUSE_404_001`。

### 1.2 `WarehouseStockFacade`（原子 CAS + 幂等流水）
- 输入明细 `StockItem(Long skuId, Integer qty)`；所有方法 **`qty > 0`（`adjustStock` 的 `deltaQty != 0`）**，否则 `422 WAREHOUSE_422_001`；`skuId` 不存在经 `ProductSkuQueryFacade` 抛 `404 PRODUCT_404_001`；仓库不存在/已删除 `404 WAREHOUSE_404_001`。
- 每个 `(warehouseId, skuId)` 库存变更均以**单条条件 `UPDATE`** 完成并校验 `affected == 1`（禁止先 SELECT 再 UPDATE）；行不存在时先 `INSERT IGNORE` 建 0 库存行，再执行条件更新。
- 全部方法写 `biz_stock_log`（只增不删），**幂等键**：`stock:{logType}:{bizNo}:{warehouseId}:{skuId}`（唯一索引兜底）；改派换仓使用独立命名空间 `stock:REASSIGN_RELEASE:{bizNo}:{fromWh}:{toWh}:{sku}` / `stock:REASSIGN_LOCK:{bizNo}:{fromWh}:{toWh}:{sku}`（**调用方须保证同一订单多次改派时 `bizNo` 唯一，如 `orderNo:reassignSeq`**，同一改派动作重试保持幂等）。
- `bizNo` 长度上限 `64` 字符（`biz_stock_log.biz_no VARCHAR(64)`，超限 `422 WAREHOUSE_422_001`）；幂等键总长上限 `128` 字符（`biz_stock_log.idempotent_key VARCHAR(128)`）：超限同样抛 `422 WAREHOUSE_422_001`（改派场景建议 `bizNo` ≤ 45 字符，如 `orderNo:reassignSeq`）；调拨服务 `ship/receive/create/cancel` 同样以 `READ_COMMITTED` 事务执行。
- 幂等语义：同一幂等键**串行**重复调用为 no-op（预查已存在则跳过，不重复扣减/释放/入库）；并发重复调用以 `READ_COMMITTED` 事务执行，条件 UPDATE 失败后会复查流水，已落流水则按幂等成功返回，库存确实不足则返回对应库存错误码；并发撞唯一键时整体回滚返回 `409 WAREHOUSE_409_004`——绝不重复扣减。
- 库存流水字段口径：`change_qty` = 良品物理库存变动量（正入负出）；`before_qty/after_qty` = 变动前后良品物理库存；锁库/释放/报损隔离不改物理库存时 `change_qty = 0`，操作数量写入 `remark`（如 `qty=3`）；`biz_type` ∈ `ORDER / PURCHASE / RETURN / TRANSFER / ADJUST`；`biz_no` = 调用方业务单号。

| 方法 | 条件 UPDATE 语义 | 流水 log_type | 失败错误码 |
|---|---|---|---|
| `purchaseIn(whId, skuId, qty, bizNo, operatorId, remark)` | `physical += qty, available += qty` | `PURCHASE_IN`（change=+qty） | — |
| `lockStock(whId, skuId, qty, bizNo, operatorId)` | `WHERE available_qty >= qty`：`locked += qty, available -= qty` | `ORDER_LOCK`（change=0, remark=qty） | `409 WAREHOUSE_409_002` 可用库存不足 |
| `releaseStock(whId, skuId, qty, bizNo, operatorId)` | `WHERE locked_qty >= qty`：`locked -= qty, available += qty` | `ORDER_RELEASE`（change=0, remark=qty） | `409 WAREHOUSE_409_003` |
| `deductOut(whId, skuId, qty, bizNo, operatorId)` | `WHERE locked_qty >= qty AND physical_qty >= qty`：`physical -= qty, locked -= qty` | `ORDER_OUT`（change=-qty） | `409 WAREHOUSE_409_003` |
| `returnGoodIn(whId, skuId, qty, bizNo, operatorId, remark)` | `physical += qty, available += qty` | `RETURN_GOOD_IN`（change=+qty） | — |
| `returnScrapIn(whId, skuId, qty, bizNo, operatorId, remark)` | **仅** `scrap_qty += qty`（不动 physical/available） | `RETURN_SCRAP_IN`（change=0, remark=`scrapQty=qty`） | — |
| `adjustStock(whId, skuId, deltaQty, bizNo, operatorId, remark)` | `WHERE physical_qty+delta >= locked_qty AND available_qty+delta >= 0 AND physical_qty+delta >= 0`：`physical += delta, available += delta` | `ADJUST`（change=delta） | `409 WAREHOUSE_409_009` |
| `lockStocks(whId, items, bizNo, operatorId)` 批量 | 合并重复 sku 后按 `skuId ASC` 排序逐条执行上述条件 UPDATE；任一不足整体回滚 | `ORDER_LOCK` | `409 WAREHOUSE_409_002` |
| `releaseStocks(whId, items, bizNo, operatorId)` 批量 | 按 `skuId ASC` 排序逐条释放 | `ORDER_RELEASE` | `409 WAREHOUSE_409_003` |
| `deductOutStocks(whId, items, bizNo, operatorId)` 批量 | 按 `skuId ASC` 排序逐条出库 | `ORDER_OUT` | `409 WAREHOUSE_409_003` |
| `reassignOrderStock(fromWhId, toWhId, items, bizNo, operatorId)` | `fromWhId == toWhId` → `422 WAREHOUSE_422_002`；合并重复 sku 后构造 `(fromWhId, sku, RELEASE)` + `(toWhId, sku, LOCK)` 操作列表，**按 `(warehouseId ASC, skuId ASC)` 确定性排序**逐一执行；任一失败整事务回滚（原仓锁定分毫不差）；`bizNo` 为本次改派动作唯一单号（如 `orderNo:seq`），支持 A→B→A 循环改派 | `ORDER_RELEASE` / `ORDER_LOCK`（幂等键 `stock:REASSIGN_RELEASE/LOCK:{bizNo}:{fromWh}:{toWh}:{sku}`，与普通锁/释键互不冲突） | `409 WAREHOUSE_409_002/003`、`422 WAREHOUSE_422_002` |
| `StockSnapshot getStock(whId, skuId)` | 只读查询；无记录 `404 WAREHOUSE_404_002` | — | `404 WAREHOUSE_404_002` |

- 批量/改派排序铁律：所有涉及多个 `(warehouse_id, sku_id)` 的批量操作先按 `(warehouseId ASC, skuId ASC)` 排序后再执行条件更新，规避跨仓/跨 SKU 行锁死锁。

### 1.3 `FreightFacade`
- `BigDecimal calculateFreight(Long templateId, BigDecimal goodsNetAmount, DeliveryType deliveryType)`
- `BigDecimal calculateFreight(Long templateId, String provinceCode, String cityCode, BigDecimal goodsNetAmount, DeliveryType deliveryType)`（支持 `region_rules` 省/市覆盖运费）
- 规则（全部 `BigDecimal` + `RoundingMode.HALF_UP` 2 位小数；`goodsNetAmount` 不允许负值，否则 `422 WAREHOUSE_422_001`；模板不存在 `404 WAREHOUSE_404_004`；模板 `status=0` 停用 `409 WAREHOUSE_409_008`）：
  1. `deliveryType == STORE_PICKUP`（门店到仓自提）→ 固定 `0.00`（先于模板校验）；
  2. 区域覆盖（可选，4 参数重载）：`region_rules` JSON `[{"provinceCode":"330000","cityCode":"330100","fee":"15.00"}]`，市级精确优先于省级通配（`cityCode` 空），命中则用区域 `fee` 作为本模板基础运费（`FIXED` 直接返回该 `fee`；`BY_AMOUNT` 未满额时收该 `fee`）；否则用模板 `base_fee`；
  3. `FREE` → `0.00`；
  4. `FIXED` → 基础运费；
  5. `BY_AMOUNT`（满额包邮）：`goodsNetAmount >= free_threshold` → `0.00`（恰好相等也包邮）；否则收基础运费。

## 2. 后台管理接口（`/api/v1/admin/warehouses/**`）

### 2.1 仓库档案（写：SUPER_ADMIN/ADMIN；读：SUPER_ADMIN/ADMIN/WAREHOUSE）
- `GET /api/v1/admin/warehouses?status=&keyword=` — `WarehouseVo[]`（`id, warehouseNo, name, type, provinceCode, cityCode, address, contactName, contactPhone, isDefault, sort, status, createTime, updateTime`）。
- `POST /api/v1/admin/warehouses` — `{ "warehouseNo": "WH-HZ", "name": "杭州区域仓", "type": "REGION", "provinceCode": "330000", "cityCode": "330100", "address": "...", "contactName": "...", "contactPhone": "...", "isDefault": false, "sort": 1 }`；`type ∈ FACTORY|REGION`（缺省 REGION）；`isDefault=true` 时事务内自动将其他仓库 `is_default` 置 0（全局唯一默认仓，**弱保证**：无数据库唯一索引兜底，极端并发写可能出现多个 `is_default=1`，此时 `matchWarehouse` 按 `sort ASC, id ASC` 确定性取首个；建议仅在后台低频配置使用）；编号重复 `409 WAREHOUSE_409_007`；默认 `status=ENABLED`。
- `PUT /api/v1/admin/warehouses/{id}` — 更新字段/启停（`status ∈ ENABLED|DISABLED`）/默认仓标记；不存在 `404 WAREHOUSE_404_001`。
- `POST /api/v1/admin/warehouses/batch-delete` — `{ "ids": [] }`；仓库存在覆盖区域或库存记录时拒绝 `409 WAREHOUSE_409_006`；逻辑删除 `deleteByIds`。
- 覆盖区域：
  - `GET /api/v1/admin/warehouses/{warehouseId}/coverages`（读：三角色）
  - `POST /api/v1/admin/warehouses/{warehouseId}/coverages`（写：SUPER_ADMIN/ADMIN）— `{ "provinceCode": "330000", "cityCode": "", "priority": 10 }`；`provinceCode` 必填（`@NotBlank @Size(max=12)`），`cityCode` 空=全省通配（`@Size(max=12)`）；同仓同省同市重复 `409 WAREHOUSE_409_007`；`priority` 缺省 0。
  - `DELETE /api/v1/admin/warehouses/coverages/{coverageId}`（写）— 不存在 `404 WAREHOUSE_404_005`。

### 2.2 运费模板（写：SUPER_ADMIN/ADMIN；读：三角色）
- `GET /api/v1/admin/warehouses/freight-templates` — `FreightTemplateVo[]`（`id, name, chargeType, baseFee, freeThreshold, regionRules, status, createTime, updateTime`；`status` 1 启用 0 停用）。
- `POST /api/v1/admin/warehouses/freight-templates` — `{ "name": "满百包邮", "chargeType": "BY_AMOUNT", "baseFee": "8.00", "freeThreshold": "100.00", "regionRules": [{"provinceCode":"330000","cityCode":"","fee":"6.00"}], "status": 1 }`；`chargeType ∈ FIXED|FREE|BY_AMOUNT`；`baseFee >= 0` 两位小数；`BY_AMOUNT` 必须 `freeThreshold > 0`；`regionRules` 每项 `fee >= 0`；违规 `422 WAREHOUSE_422_003`。
- `PUT /api/v1/admin/warehouses/freight-templates/{id}` — 同上校验；不存在 `404 WAREHOUSE_404_004`。
- `POST /api/v1/admin/warehouses/freight-templates/batch-delete` — `{ "ids": [] }`（物理删除，`deleteByIds`）。

### 2.3 库存操作与查询（三角色）
- `POST /api/v1/admin/warehouses/stocks/purchase-in` — `{ "warehouseId": 7001, "skuId": 8001, "qty": 10, "bizNo": "PO-001", "remark": "期初入库" }` → 返回 `StockSnapshot`。
- `POST /api/v1/admin/warehouses/stocks/adjust` — `{ "warehouseId": 7001, "skuId": 8001, "deltaQty": -2, "bizNo": "ADJ-001", "remark": "盘亏" }` → 返回 `StockSnapshot`；调整后不合法 `409 WAREHOUSE_409_009`。
- `GET /api/v1/admin/warehouses/stocks?warehouseId=&skuId=&lowStockThreshold=&page=1&size=20` — 分页 `PageResultVo<WarehouseStockVo>`（`records`：`id, warehouseId, warehouseName, skuId, physicalQty, lockedQty, availableQty, scrapQty, version, updateTime`；`total/page/size`）；`lowStockThreshold` 传入时仅返回 `available_qty <= threshold` 记录。
- `GET /api/v1/admin/warehouses/stock-logs?warehouseId=&skuId=&logType=&bizNo=&page=1&size=20` — 分页 `PageResultVo<StockLogVo>`（`id, warehouseId, skuId, logType, changeQty, beforeQty, afterQty, bizType, bizNo, operatorId, remark, idempotentKey, createTime`），按 `id DESC`。
- `operatorId` 一律取当前登录用户（服务端），不接受请求体传入。

### 2.4 调拨单（三角色）
- `POST /api/v1/admin/warehouses/transfers` — `{ "fromWarehouseId": 7001, "toWarehouseId": 7002, "items": [{"skuId": 8001, "qty": 5}], "remark": "补货" }`：
  - `from == to` → `422 WAREHOUSE_422_002`；仓库/SKU 不存在 → `404`；items 为空或 qty<=0 由 Bean Validation 拦截返回 `400 COMMON_400_001`（服务层另有 `422 WAREHOUSE_422_001` 兜底）；合并重复 sku；
  - 生成 `transfer_no = "TR" + id`，`items` 落 JSON，`total_qty`，`status = WAIT_SHIP`；返回 `StockTransferVo`。
- `GET /api/v1/admin/warehouses/transfers/{id}` — 详情；不存在 `404 WAREHOUSE_404_003`。
- `GET /api/v1/admin/warehouses/transfers?status=&fromWarehouseId=&toWarehouseId=&page=1&size=20` — 分页 `PageResultVo<StockTransferVo>`（按 `id DESC`）。
- 状态机（全部条件 `UPDATE` 校验 `affected == 1`，非法状态/重复确认 → `409 WAREHOUSE_409_005`）：
  - `POST /api/v1/admin/warehouses/transfers/{id}/ship`：`WAIT_SHIP → IN_TRANSIT`（写 `shipped_time`），同事务内调仓库存 `TRANSFER_OUT`（源仓 `physical/available` 各减 qty，按 `skuId ASC` 排序，幂等键 `stock:TRANSFER_OUT:{transferNo}:{fromWh}:{sku}`；源仓可用不足 `409 WAREHOUSE_409_002` 整体回滚）；
  - `POST /api/v1/admin/warehouses/transfers/{id}/receive`：`IN_TRANSIT → COMPLETED`（写 `received_time`），同事务内目标仓 `TRANSFER_IN`（`physical/available` 各加 qty，幂等键 `stock:TRANSFER_IN:{transferNo}:{toWh}:{sku}`）；
  - `POST /api/v1/admin/warehouses/transfers/{id}/cancel`：仅 `WAIT_SHIP → CANCELLED`（不动库存）；`IN_TRANSIT` / `COMPLETED` / `CANCELLED` 一律 `409 WAREHOUSE_409_005`。
  - 并发重复 `ship`/`receive` 仅一方成功（状态 CAS + 库存流水唯一幂等键双保险）。

## 3. 数据模型映射（V1 真实列）
- 报损隔离库存 = `biz_warehouse_stock.scrap_qty`（对应文中 `damaged_stock` 概念）。
- 库存不变量：`available_qty = physical_qty - locked_qty`（所有更新保证）；`locked_qty <= physical_qty`；`available_qty / physical_qty / locked_qty / scrap_qty >= 0`。
- 调拨明细以 JSON 数组存于 `biz_stock_transfer.items`：`[{ "skuId": 8001, "qty": 5 }]`。

## 4. 新增公共枚举（同步 docs/03）
- `WarehouseType`（`biz_warehouse.type`）：`FACTORY`、`REGION`
- `WarehouseStatus`（`biz_warehouse.status`）：`ENABLED`、`DISABLED`
- `TransferStatus`（`biz_stock_transfer.status`）：`WAIT_SHIP`、`IN_TRANSIT`、`COMPLETED`、`CANCELLED`
- `FreightChargeType`（`biz_freight_template.charge_type`）：`FIXED`、`FREE`、`BY_AMOUNT`

## 5. 错误码（WAREHOUSE 段，同步 docs/03）

| 错误码 | HTTP | 消息 | 场景 |
|---|---|---|---|
| `WAREHOUSE_404_001` | 404 | 仓库不存在 | 仓库 CRUD / 库存操作 / 调拨 |
| `WAREHOUSE_404_002` | 404 | 库存记录不存在 | getStock 无记录 |
| `WAREHOUSE_404_003` | 404 | 调拨单不存在 | 调拨查询/流转 |
| `WAREHOUSE_404_004` | 404 | 运费模板不存在 | 运费模板 CRUD / 计算 |
| `WAREHOUSE_404_005` | 404 | 覆盖区域记录不存在 | 删除覆盖区域 |
| `WAREHOUSE_409_001` | 409 | 该仓库不覆盖门店收货区域 | matchWarehouse 无匹配且无默认总厂仓 |
| `WAREHOUSE_409_002` | 409 | 可用库存不足 | lockStock / 调拨调出库存不足 |
| `WAREHOUSE_409_003` | 409 | 库存锁定已过期或已释放 | releaseStock / deductOut 锁定不足 |
| `WAREHOUSE_409_004` | 409 | 库存并发冲突，请重试 | 流水唯一键并发冲突 |
| `WAREHOUSE_409_005` | 409 | 调拨单状态不允许该操作 | 非法状态流转 / 重复确认 / 在途取消 |
| `WAREHOUSE_409_006` | 409 | 仓库存在覆盖区域或库存记录，不可删除 | 仓库批量删除被引用阻止 |
| `WAREHOUSE_409_007` | 409 | 仓库编号或覆盖区域已存在 | 唯一键冲突（warehouse_no / coverage） |
| `WAREHOUSE_409_008` | 409 | 运费模板已停用 | 计算运费时模板 status=0 |
| `WAREHOUSE_409_009` | 409 | 库存调整后不合法（physical < locked 或 available < 0） | adjustStock 条件不满足 |
| `WAREHOUSE_422_001` | 422 | 数量或参数不合法（qty 必须大于 0 等） | 库存操作 / 调拨 items 校验 |
| `WAREHOUSE_422_002` | 422 | 调出仓与调入仓不能相同 | 创建调拨 / 改派换仓 |
| `WAREHOUSE_422_003` | 422 | 运费模板配置不合法 | chargeType/baseFee/freeThreshold/regionRules |
| `WAREHOUSE_422_004` | 422 | 仓库配置不合法 | type/status/默认仓等非法 |
