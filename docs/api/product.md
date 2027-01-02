# docs/api/product.md — product 商品域滚动接口契约（Sprint 1 / Task 1.2）

> 状态：滚动契约（Sprint 1 Task 1.2，2026-12-30；Task 1.6 收尾更新）。表名/列名以 `V1__init.sql` + `V5__s1_product_gift_flag.sql` 为准：Task 1.2 未新增迁移；Task 1.6 新增纯增量 V5，为 `biz_product_sku` 追加 `is_gift_only TINYINT NOT NULL DEFAULT 0`（赠品专用标识）；V1~V4 未改动。
> 通用约定：响应 `ApiResult<T>`；失败 `code` 为错误码、HTTP 状态码取中段；`BigDecimal` 统一输出 JSON 字符串（`toPlainString`，价格内部 `setScale(2, RoundingMode.HALF_UP)`）；`LocalDateTime` 统一 `yyyy-MM-dd HH:mm:ss`。
> 鉴权：`/api/**` 需 `satoken` 头。后台商品接口 `@SaCheckRole({SUPER_ADMIN, ADMIN}, OR)`；门店端接口 `@RequireStoreMember`（复用 auth 门店上下文，当前门店必须为启用成员）。跨模块读写门店信息严格通过 `common` 侧 SPI 桥接（`StoreContextProvider` / `StoreProfileProvider`），**product 不依赖 customer 内部 mapper/entity**。

## 0. 枚举与关键字段映射（V1 真实列）

| 语义 | V1 列 | 取值（docs/03） |
|---|---|---|
| SKU/SPU 上下架 | `status` | `ProductStatus`：`ON_SHELF` / `OFF_SHELF` |
| 分类状态 | `biz_category.status` | `CategoryStatus`：`ENABLED` / `DISABLED` |
| 区域限售规则 | `biz_sku_area_rule`：`target_type`、`target_id`、`rule_type`、`province_code`（空=全部）、`city_code`（空=全省）、`status`（1 启用） | `AreaTargetType`：`SKU`/`SPU`；`AreaRuleType`：`ALLOW`/`DENY` |
| 4 级价格类型 | 快照 `priceType` | `PriceType`：`STORE_SPECIFIC` / `TIER_REGION` / `LADDER` / `BASE` |
| 买赠规则类型 | `biz_promo_gift_rule.rule_type` | `GiftRuleType`：`BUY_X_GIFT_Y` / `FULL_AMOUNT_GIFT` |
| 叠加开关（stackable） | `biz_promo_gift_rule.per_tier`（1=按门槛倍数叠加；0=仅送一份） | 对应文档/接口中的 `stackable` 语义 |
| 规则状态 | `biz_promo_gift_rule.status` | `PromoRuleStatus`：`ENABLED` / `DISABLED` |
| 阶梯/满额门槛 | `threshold_qty` / `threshold_amount`；阶梯 `min_qty`/`max_qty`（闭区间，`max_qty` 空=无上限） | — |
| 赠品参考正价 `giftRefPrice` | 赠品 SKU 的 `biz_product_sku.base_price` 快照 | `DECIMAL(12,2)` |
| 赠品专用标识（V5） | `biz_product_sku.is_gift_only` | `1`=仅赠品（不可作为普通商品购买/报价/下单/详情/加购，`422 PRODUCT_422_004`）；`0`=正常在售商品（可售卖，也可同时作为买赠规则赠品发放） |

## 1. 后台管理接口（`/api/v1/admin/products/**`，`SUPER_ADMIN` / `ADMIN`）

> 非管理员调用一律 `403 AUTH_403_001`。批量删除统一使用 MyBatis-Plus `deleteByIds`（逻辑删除 `deleted=1`），禁用 `deleteBatchIds`。

### 1.1 分类
- `GET /api/v1/admin/products/categories` — 全部分类（按 `sort ASC, id ASC`）；含分类下的子分类/商品不做联表。
- `POST /api/v1/admin/products/categories` — `{ "parentId": 0, "name": "碳酸饮料", "icon": "...", "sort": 0 }`（`parentId` 缺省 0；父分类不存在 `PRODUCT_404_002`）；默认 `status=ENABLED`；返回 `CategoryVo`。
- `PUT /api/v1/admin/products/categories/{id}` — 可更新 `parentId/name/icon/sort/status`（`status ∈ ENABLED|DISABLED`，禁止把 parent 设为自身或形成环 → `PRODUCT_422_005`）。
- `POST /api/v1/admin/products/categories/batch-delete` — `{ "ids": [1,2] }`；存在未删除子分类或未删除 SPU 引用 → `409 PRODUCT_409_003`；成功返回 `{ "deleted": 2 }`。

### 1.2 SPU
- `GET /api/v1/admin/products/spus?categoryId=&status=&keyword=` — 列表（`keyword` 模糊匹配 `name`/`spu_code`；不传 `status` 返回全部状态，便于后台管理）。
- `POST /api/v1/admin/products/spus` — `{ "categoryId": 1, "spuCode": "SPU-COLA", "name": "XX 可乐", "brand": "...", "unit": "箱", "spec": "330ml*24", "mainImage": "...", "images": ["a.jpg"], "description": "...", "sort": 0, "status": "OFF_SHELF" }`；`categoryId` 必须存在（`PRODUCT_404_002`）；`spuCode` 冲突 `409 PRODUCT_409_002`；`status` 缺省 `OFF_SHELF`。
- `PUT /api/v1/admin/products/spus/{id}` — 更新字段（含 `status` 上下架 `ON_SHELF`/`OFF_SHELF`）；不存在 `404 PRODUCT_404_001`。**PUT 语义说明**：必填字段必须传；可选字段（`brand/spec/mainImage/images/description` 等）传 `null` 或缺省表示保留原值（当前不支持通过 `null` 清空可空字段）。
- `POST /api/v1/admin/products/spus/batch-delete` — `{ "ids": [] }`；存在未删除 SKU 引用 → `409 PRODUCT_409_003`。

### 1.3 整箱 SKU
- `GET /api/v1/admin/products/skus?spuId=&status=&keyword=` — 返回 `SkuAdminVo`（含 `isGiftOnly` 0/1）。
- `POST /api/v1/admin/products/skus` — `{ "spuId": 1, "skuCode": "SKU-COLA-330", "name": "XX 可乐 330ml 整箱", "flavor": "原味", "spec": "330ml*24", "boxQty": 24, "basePrice": "36.00", "moq": 1, "mixGroup": "COLA-330", "weight": "13.50", "sort": 0, "status": "OFF_SHELF", "isGiftOnly": 0 }`
  - `basePrice` 必填且 ≥ 0（`BigDecimal`，最多 2 位小数，入库前 `setScale(2, HALF_UP)`）；`boxQty`、`moq` ≥ 1；`spuId` 不存在 `404 PRODUCT_404_001`；`skuCode` 冲突 `409 PRODUCT_409_002`。
  - `isGiftOnly`（V5 `biz_product_sku.is_gift_only`）：`0` 正常商品（缺省，可售卖且可兼作赠品）/`1` 赠品专用（不可作为普通商品直接购买/报价/下单）；其他值 `422 PRODUCT_422_005`。
- `PUT /api/v1/admin/products/skus/{id}` — 更新（含上下架 `status`、`isGiftOnly`）；可选字段（`flavor/spec/mixGroup/weight/isGiftOnly` 等）`null`/缺省表示保留原值（同 SPU PUT 语义）。
- `POST /api/v1/admin/products/skus/batch-delete` — `{ "ids": [] }`。

### 1.4 区域限售规则（`biz_sku_area_rule`）
- `GET /api/v1/admin/products/area-rules?targetType=&targetId=` — 列表（缺省按全部）。
- `POST /api/v1/admin/products/area-rules` — `{ "targetType": "SKU", "targetId": 101, "ruleType": "DENY", "provinceCode": "330000", "cityCode": "330100" }`；`targetType ∈ SKU|SPU`，目标不存在 `404 PRODUCT_404_001`；`ruleType ∈ ALLOW|DENY`；`provinceCode` 空=全国，`cityCode` 空=全省通配。
- `POST /api/v1/admin/products/area-rules/batch-delete` — `{ "ids": [] }`。

### 1.4.1 专属价格配置（`biz_sku_store_price` / `biz_sku_tier_region_price` / `biz_sku_ladder_price`，Task 1.6 补齐）
> 仅 `SUPER_ADMIN` / `ADMIN`；非管理员 `403 AUTH_403_001`。价格统一校验：`BigDecimal` **> 0** 且最多两位小数，入库前 `setScale(2, HALF_UP)`，否则 `422 PRODUCT_422_005`；`skuId` 不存在 `404 PRODUCT_404_001`；配置记录不存在 `404 COMMON_404_001`；唯一键冲突 `409 PRODUCT_409_002`。

- **单店专属价** `biz_sku_store_price`（唯一键 `uk_sku_store_price(sku_id, store_id)`）：
  - `GET /api/v1/admin/products/store-prices?skuId=&storeId=` — `StorePriceVo[]`（`id, skuId, storeId, price, effectiveStart, effectiveEnd, status, createTime, updateTime`）。
  - `POST /api/v1/admin/products/store-prices` — `{ "skuId": 101, "storeId": 9101, "price": "35.00", "effectiveStart": "2026-01-01 00:00:00", "effectiveEnd": "2027-01-01 00:00:00", "status": 1 }`；`storeId` 须存在（`StoreProfileProvider`，否则 `404 COMMON_404_001`）；`effectiveStart > effectiveEnd` → `422 PRODUCT_422_005`；同 `(skuId, storeId)` 重复 → `409 PRODUCT_409_002`；`status` 缺省 `1`（仅 `0/1`）。
  - `PUT /api/v1/admin/products/store-prices/{id}` — 全量更新同字段校验（`null` 清空生效区间；`status` 缺省 `1`）；改为已存在的 `(skuId, storeId)` → `409 PRODUCT_409_002`；不存在 `404 COMMON_404_001`。
  - `DELETE /api/v1/admin/products/store-prices/{id}` — 成功返回 `true`；不存在 `404 COMMON_404_001`。
- **客户等级/区域价** `biz_sku_tier_region_price`（无唯一键，按 `priority` 取确定性最高优先级，见 §5）：
  - `GET /api/v1/admin/products/tier-region-prices?skuId=` — `TierRegionPriceVo[]`（`id, skuId, customerLevel, provinceCode, cityCode, price, priority, status, createTime, updateTime`）。
  - `POST /api/v1/admin/products/tier-region-prices` — `{ "skuId": 101, "customerLevel": "STANDARD", "provinceCode": "330000", "cityCode": "330100", "price": "33.00", "priority": 10, "status": 1 }`；`customerLevel` 可空（空=不限），非空须为 `CustomerLevel` 枚举值（否则 `422 PRODUCT_422_005`）；`provinceCode`/`cityCode` 空串或 `null` 归一为 `""`；`priority` 缺省 `0`；`status` 缺省 `1`。
  - `PUT /api/v1/admin/products/tier-region-prices/{id}` — 全量更新同上；不存在 `404 COMMON_404_001`。
  - `DELETE /api/v1/admin/products/tier-region-prices/{id}` — 成功返回 `true`；不存在 `404 COMMON_404_001`。
- **整箱阶梯价** `biz_sku_ladder_price`（唯一键 `uk_ladder_sku_min(sku_id, min_qty)`；闭区间 `[minQty, maxQty]`，`maxQty=null` 表示无上限）：
  - `GET /api/v1/admin/products/ladder-prices?skuId=` — `LadderPriceAdminVo[]`（`id, skuId, minQty, maxQty, price, status, createTime, updateTime`），按 `minQty ASC, id ASC`。
  - `POST /api/v1/admin/products/ladder-prices` — `{ "skuId": 101, "minQty": 1, "maxQty": 9, "price": "35.00", "status": 1 }`；`minQty >= 1` 且 `maxQty == null || maxQty >= minQty`（否则 `422 PRODUCT_422_005`）；同 `(skuId, minQty)` 重复 → `409 PRODUCT_409_002`；与同 SKU 已有阶梯（含停用）**区间重叠** → `422 PRODUCT_422_005`。
  - `PUT /api/v1/admin/products/ladder-prices/{id}` — 全量更新同上（排除自身做唯一与重叠校验）；不存在 `404 COMMON_404_001`。
  - `DELETE /api/v1/admin/products/ladder-prices/{id}` — 成功返回 `true`；不存在 `404 COMMON_404_001`。

### 1.5 买赠/满赠规则（`biz_promo_gift_rule`）
- `GET /api/v1/admin/products/promo-rules`
- `POST /api/v1/admin/products/promo-rules` — 请求体 `PromoRuleSaveRequest`：
  ```json
  {
    "name": "买5送1", "ruleType": "BUY_X_GIFT_Y", "mainSkuId": 101, "giftSkuId": 105,
    "thresholdQty": 5, "thresholdAmount": null, "giftQty": 1, "stackable": true,
    "maxGiftQty": 10, "startTime": "2026-12-01 00:00:00", "endTime": "2027-01-01 23:59:59",
    "priority": 10, "status": "ENABLED", "remark": ""
  }
  ```
  - `BUY_X_GIFT_Y`：`thresholdQty` 必填 ≥1（`thresholdAmount` 忽略为空）；`FULL_AMOUNT_GIFT`：`thresholdAmount` 必填 >0（两位小数，`thresholdQty` 忽略为空）。
  - `giftSkuId` 必须存在（`404 PRODUCT_404_001`）且 `giftSkuId != mainSkuId`；`mainSkuId` 空表示适用全部主品；`giftQty` ≥ 1；`stackable` 缺省 `true`（映射 `per_tier` 1/0）；`maxGiftQty` 若提供 ≥1；`startTime/endTime` 若同时提供必须 `startTime <= endTime`；`status` 缺省 `ENABLED`；配置不合法统一 `422 PRODUCT_422_005`。
- `PUT /api/v1/admin/products/promo-rules/{id}` — 全量更新同创建校验；不存在 `404 PRODUCT_404_003`。显式全量落库：允许传入 `null` 清空可空字段（`mainSkuId`/`maxGiftQty`/`startTime`/`endTime`/`remark` 等），切换 `ruleType` 时未使用门槛字段置空。
- `POST /api/v1/admin/products/promo-rules/batch-delete` — `{ "ids": [] }`。

## 2. 门店端接口（`/api/v1/store/**`，`@RequireStoreMember`，当前门店来自服务端 `StoreContext`）

### 2.0 门店端启用分类列表（Sprint 3 移动端支持）
- `GET /api/v1/store/categories` — `@RequireStoreMember`，仅返回 `biz_category.status = 'ENABLED'` 且未删除的分类，按 `sort ASC, id ASC`；响应 `CategoryVo[]`（`id, parentId, name, icon, sort, status, createTime, updateTime`），供移动端分类页展示真实分类名称（不再仅依赖 `categoryId`）。

### 2.1 商品浏览（`GET /api/v1/store/products`、`GET /api/v1/store/products/{skuId}`）
- 仅返回 **SKU `ON_SHELF` 且所属 SPU `ON_SHELF` 且未删除且 `is_gift_only=0`** 的商品；强制经过区域防串货过滤（不可售 SKU 在列表直接过滤，详情返回 `422 PRODUCT_422_001`；已下架/不存在详情返回 `409 PRODUCT_409_001` / `404 PRODUCT_404_001`；`is_gift_only=1` 赠品专用 SKU 列表过滤，详情返回 `422 PRODUCT_422_004`）。支持 `categoryId`、`keyword`（SPU/SKU 名称模糊）。
- **防扒价（后端硬脱敏）**：当前门店 `StoreContext.storeAuthStatus != APPROVED`（`PENDING`/`REJECTED`）时：
  - 列表/详情响应 JSON 中所有价格字段一律为 `null`：`basePrice`、`storeSpecificPrice`、`ladderPrices`（整体 `null`）；非价格字段（`skuName/spuName/主图/规格/moq/mixGroup/boxQty` 等）正常返回；
  - `wholesalePriceVisible=false`；`APPROVED` 时 `wholesalePriceVisible=true` 且价格字段以两位小数字符串返回。
- 列表响应 `data`：`StoreSkuVo[]`：
  ```json
  { "skuId": 101, "spuId": 1, "skuCode": "SKU-COLA-330", "skuName": "...", "spuName": "...",
    "categoryId": 1, "flavor": "原味", "spec": "330ml*24", "boxQty": 24,
    "mainImage": "...", "moq": 1, "mixGroup": "COLA-330", "basePrice": "36.00",
    "wholesalePriceVisible": true }
  ```
- 详情响应 `data`：`StoreSkuDetailVo` 在上述字段基础上增加 `brand/unit/description/status/storeSpecificPrice/ladderPrices:[{"minQty":1,"maxQty":9,"price":"35.00"}]`。

### 2.2 报价预览 `POST /api/v1/store/products/quote`
- 请求体（`QuoteRequest`）：
  ```json
  { "items": [ { "skuId": 101, "qty": 10 }, { "skuId": 102, "qty": 5 } ] }
  ```
  - **绝不接受前端价格字段**（只认 `skuId + qty`，全部后端重算）。
- 处理顺序：
  1. 当前门店认证状态必须 `APPROVED`，否则 `400 STORE_400_001`（报价/结算接口一律拒绝未认证门店）；
  2. `validatePurchaseRules(storeId, items)`：存在性/上架 → 赠品单独下单拦截 → 区域可售 → MOQ/混批；
  3. 逐行 4 级价格引擎计算 `unitPrice / priceType / matchedRuleId / lineAmount`；
  4. 买赠引擎计算赠品快照（主品实付净额 = 各行 `lineAmount` 之和，不含运费）；
  5. 汇总 `goodsAmount`、`totalAmount = goodsAmount`。
- 响应 `data`（`QuoteResultVo`）：
  ```json
  {
    "items": [ { "skuId": 101, "skuName": "...", "qty": 10, "unitPrice": "33.00",
                 "priceType": "LADDER", "matchedRuleId": 501, "lineAmount": "330.00" } ],
    "goodsAmount": "330.00",
    "totalAmount": "330.00",
    "gifts": [ { "promoRuleId": 701, "ruleType": "BUY_X_GIFT_Y", "triggerThreshold": "5",
                 "giftSkuId": 105, "giftSkuName": "XX 可乐赠饮", "giftQty": 2, "giftRefPrice": "24.00" } ]
  }
  ```
  - `triggerThreshold`：`BUY_X_GIFT_Y` 为箱数（BigDecimal，如 `"5"`），`FULL_AMOUNT_GIFT` 为金额（两位小数如 `"100.00"`）。
  - **仅 `is_gift_only=1` 的赠品专用 SKU** 出现在报价/下单明细中 → `422 PRODUCT_422_004`；`is_gift_only=0` 的正常商品可正常报价/下单，同时也可作为买赠规则 `gift_sku_id` 发放（如“买 10 箱正常可乐送 1 箱同款正常可乐”）。

### 2.3 常购清单（`/api/v1/store/favorites`）
- 归属一律取服务端 `StoreContext.currentStoreId`；**请求参数中的 `storeId` 被忽略，不参与任何查询**（防 IDOR）。
- `GET /api/v1/store/favorites` — 当前门店常购列表 `StoreFavoriteVo[]`（`favoriteId, skuId, skuName, basePrice, freqCount, lastOrderTime, createTime`）；列表同步套用区域防串货过滤（不可售/`is_gift_only=1` 赠品专用 SKU 不出现）与防扒价脱敏（未认证门店 `basePrice = null`）。
- `POST /api/v1/store/favorites` — `{ "skuId": 101 }`；SKU 必须存在/上架/非赠品专用（`is_gift_only=1` → `422 PRODUCT_422_004`）/本店区域可售（否则 `404/409/422 PRODUCT_422_001`）；重复收藏**幂等**：已存在直接返回原记录（不报错、不新增行）。
- `DELETE /api/v1/store/favorites/{favoriteId}` — 记录不存在 `404 PRODUCT_404_004`；记录属于其他门店 → `403 PRODUCT_403_001`；成功删除返回 `{"deleted": true}`。

## 3. 对外 Facade（供 `order` / `sfa` 等模块调用，位于 `product.facade`）

### 3.1 `ProductPricingFacade`
- `PriceQuoteSnapshot calculatePrice(Long storeId, Long skuId, int qty)` / `List<PriceQuoteSnapshot> calculatePrices(Long storeId, List<PurchaseItem> items)`
  - 入口强制校验：门店不存在 `404 COMMON_404_001`；门店 `auth_status != APPROVED` 直接抛 `400 STORE_400_001`（防扒价兜底，调用方无法绕过）。
  - `PriceQuoteSnapshot`（不可变快照）：`skuId`、`skuName`、`unitPrice`、`priceType`、`matchedRuleId`、`qty`、`lineAmount`（`unitPrice × qty`，`HALF_UP` 2 位）。
  - 校验 SKU 未删除、SKU 与 SPU 均为 `ON_SHELF`（否则 `PRODUCT_404_001` / `PRODUCT_409_001`）；`qty >= 1`。
- `void validatePurchaseRules(Long storeId, List<PurchaseItem> items)`（同样强制门店 `APPROVED`，否则 `400 STORE_400_001`）
  - 同一 `skuId` 重复行合并数量；依次校验上架、`is_gift_only=1` 赠品专用拦截（`PRODUCT_422_004`）、区域可售（`PRODUCT_422_001`）、MOQ/混批（`PRODUCT_422_002` / `PRODUCT_422_003`）。

### 3.2 `PromoGiftFacade`
- `List<GiftSnapshot> calculateGifts(Long storeId, List<PromoItem> items)`，`PromoItem(skuId, skuName, qty, lineAmount)` 由调用方（order 计价完成后）传入。
- `GiftSnapshot`：`promoRuleId`、`ruleType`、`triggerThreshold`、`giftSkuId`、`giftSkuName`、`giftQty`、`giftRefPrice`。

## 4. 区域防串货判定算法（`SkuAreaRuleEvaluator`）

对某 SKU，取其 **SKU 级规则（`target_type=SKU, target_id=skuId`）与所属 SPU 级规则（`target_type=SPU, target_id=spuId`）的并集**（仅 `status=1`）：
1. 规则命中：`(province_code = '' OR province_code = 门店 province_code)` 且 `(city_code = '' OR city_code = 门店 city_code)`。
2. 无任何规则 → **允许**（全国可见可售）。
3. 存在任一命中 `DENY` → **拒绝**（`DENY` 优先于 `ALLOW`）。
4. 存在 `ALLOW` 规则但未命中任何 `ALLOW`（即白名单非空且全部不命中）→ **拒绝**。
5. 否则允许。
- 列表场景对不可售 SKU 直接过滤；详情/报价/收藏/校验接口被拒统一 `422 PRODUCT_422_001`。

## 5. 4 级专属价格责任链（`ProductPricingFacadeImpl`）

严格优先级（`CalculatePrice(storeId, skuId, qty)`）：

1. **`STORE_SPECIFIC`**：`biz_sku_store_price`（`sku_id + store_id` 唯一，`status=1`，`effective_start <= now or null`，`effective_end >= now or null`）→ `matchedRuleId = 该行 id`。
2. **`TIER_REGION`**：`biz_sku_tier_region_price`（`status=1`），按门店 `customer_level / province_code / city_code` 过滤后取确定性的最高优先级，`matchedRuleId = 该行 id`：
   - 匹配条件：`customer_level ∈ {门店 customer_level, ''}`、`province_code ∈ {门店 province_code, ''}`、`city_code ∈ {门店 city_code, ''}`；
   - 细化优先级 rank（数值越小越优先）：
     1. `(tier + city)`：`customer_level` 非空且 `city_code` 非空（`province_code` 为空或匹配）
     2. `(tier + province)`：`customer_level` 非空、`province_code` 非空、`city_code` 为空
     3. `(tier only)`：仅 `customer_level` 非空
     4. `(city only)`：`customer_level` 空、`city_code` 非空
     5. `(province only)`：`customer_level` 空、`province_code` 非空、`city_code` 空
     6. （兜底）三列均空：全国通用等级价，最低优先级
   - 同 rank 排序：`priority DESC, id ASC`。
3. **`LADDER`**：`biz_sku_ladder_price`（`status=1` 且 `min_qty <= qty <= max_qty`（`max_qty` 空=无上限）），多条命中取 `min_qty` 最大者（并列取 `id` 最小），`matchedRuleId = 该行 id`。
4. **`BASE`**：`biz_product_sku.base_price`，`matchedRuleId = null`。

- 计算：`unitPrice = unitPrice.setScale(2, RoundingMode.HALF_UP)`；`lineAmount = unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP)`；所有金额 `BigDecimal`，严禁 `float/double`。

## 6. MOQ 与跨口味混批（`validatePurchaseRules`）

1. 合并同一 `skuId` 的重复明细数量后逐项校验（顺序：SKU/SPU 存在与上架 → 赠品单独下单 `PRODUCT_422_004` → 区域可售 `PRODUCT_422_001`）。
2. **单品 MOQ**：`mix_group` 为空/空的字符串 → 必须 `qty >= moq`，否则 `422 PRODUCT_422_002`。
3. **跨口味混批（`mix_group` 非空）**：同一 `mix_group` 的多个 SKU 可合并计算箱数；要求组内**合计箱数 ≥ 组内所购 SKU 的 `moq` 最大值**（每个 SKU 至少 1 箱），不满足 → `422 PRODUCT_422_003`。不同 `mix_group` 互不混合。

## 7. 买赠/满赠计算引擎（`PromoGiftEngine` / `PromoGiftFacade`）

- 参与计算的规则：`deleted=0 AND status='ENABLED'` 且（`start_time IS NULL OR start_time <= now`）且（`end_time IS NULL OR end_time >= now`）；按 `priority DESC, id ASC` 遍历；未到生效期/已过期/已禁用规则**不生效**。
- 适用主品集合：`main_sku_id IS NULL` → 全部主品明细；否则仅 `sku_id = main_sku_id` 的明细。
- `BUY_X_GIFT_Y`：`triggerQty = Σ 适用主品 qty`；`triggerQty < threshold_qty` 不生效；倍数 `m = floor(triggerQty / threshold_qty)`；`stackable=true`（`per_tier=1`）→ `giftQty = m × rule.gift_qty`；`stackable=false`（`per_tier=0`）→ `giftQty = rule.gift_qty`（不叠加）；若 `max_gift_qty` 非空取 `min(giftQty, max_gift_qty)`。`triggerThreshold = BigDecimal(threshold_qty)`。
- `FULL_AMOUNT_GIFT`：`baseAmount = Σ 适用主品 lineAmount`（**实付净额，不含运费**）；`baseAmount < threshold_amount`（恰好达标即 `==` 生效；差 0.01 不达标）不生效；`m = floor(baseAmount / threshold_amount)`；叠加逻辑同上；`triggerThreshold = threshold_amount`。
- 赠品快照字段：`promoRuleId / ruleType / triggerThreshold / giftSkuId / giftSkuName / giftQty / giftRefPrice`（赠品 SKU 的 `base_price`，两位小数）；发放前校验赠品 SKU 与所属 SPU 均 `ON_SHELF` 且通过门店区域限售（`SkuAreaRuleEvaluator.isAllowedForSale`），不满足（含已删除/下架/跨区 DENY/未命中 ALLOW 白名单）时跳过该规则并记录 `WARN` 日志（不中断主品正常下单/报价）。
- 赠品专用 SKU 判定：仅以 `biz_product_sku.is_gift_only = 1`（V5 列）作为「仅赠品」标识，禁止作为普通商品直接购买/报价/下单（`422 PRODUCT_422_004`）；不再根据 `biz_promo_gift_rule.gift_sku_id` 反推拦截，正常在售商品（`is_gift_only=0`）可同时作为主品售卖与赠品发放。

## 8. 错误码（PRODUCT 段，同步 docs/03）

| 错误码 | HTTP | 消息 | 场景 |
|---|---|---|---|
| `STORE_400_001` | 400 | 门店认证未通过，价格暂不展示 | 未认证门店调报价接口（复用 STORE 段错误码） |
| `PRODUCT_403_001` | 403 | 无权操作该门店资源（归属校验失败） | 常购清单跨门店删除等 IDOR |
| `PRODUCT_404_001` | 404 | 商品或 SKU 不存在 | SKU/SPU/区域规则目标/赠品 SKU 不存在 |
| `PRODUCT_404_002` | 404 | 商品分类不存在 | 分类/SPU 关联分类不存在 |
| `PRODUCT_404_003` | 404 | 赠品规则不存在 | 更新买赠规则不存在 |
| `PRODUCT_404_004` | 404 | 常购记录不存在 | 删除常购记录不存在 |
| `PRODUCT_409_001` | 409 | 商品已下架 | 门店端详情/下单校验 SKU 或 SPU 下架 |
| `PRODUCT_409_002` | 409 | 编码已存在 | SPU/SKU 编码唯一冲突；单店专属价 `(sku_id,store_id)` 或阶梯价 `(sku_id,min_qty)` 唯一冲突 |
| `PRODUCT_409_003` | 409 | 存在关联子分类或商品，不可删除 | 分类/SPU 批量删除被引用阻止 |
| `PRODUCT_422_001` | 422 | 收货地区不支持销售该商品 | 区域限售拒绝（列表过滤/详情/报价） |
| `PRODUCT_422_002` | 422 | 未达到起订量（MOQ） | 非混批 SKU `qty < moq` |
| `PRODUCT_422_003` | 422 | 不满足混批规则 | 混批组合计箱数不足 |
| `PRODUCT_422_004` | 422 | 未满足买赠条件，赠品不可单独下单 | `is_gift_only=1` 赠品专用 SKU 进入加购/报价/下单/详情 |
| `PRODUCT_422_005` | 422 | 商品参数配置不合法 | 分类环、阶梯/门槛/时间窗/价格精度/`isGiftOnly` 非 0/1/专属价 ≤0 或超两位小数/有效期倒挂/阶梯区间重叠/赠品与主品相同等配置非法 |

### 3.3 `ProductSkuQueryFacade`（最小只读 SKU 查询）
- `void requireSkuExists(Long skuId)`：校验 SKU 存在（未逻辑删除），不存在抛 `404 PRODUCT_404_001`；供 `warehouse` 等模块校验 SKU 存在性（不暴露 product 内部 mapper/entity）。

> 扩展（Task 1.4）：`ProductSkuQueryFacade` 追加 `getSkuBasic(skuId)`（SKU/SPU 基础快照）与 `isAreaAllowed(skuId, provinceCode, cityCode)`（区域可售判定），供 order 购物车/一键再来一单过滤使用。
> 扩展（Task 1.6）：`ProductSkuBasic` 追加 `giftOnly`（对应 V5 `biz_product_sku.is_gift_only=1`），供 order 购物车加购/列表过滤与一键再来一单跳过赠品专用 SKU。
