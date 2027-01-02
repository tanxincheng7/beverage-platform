# docs/api/sfa.md — sfa 0 元拜访打卡、后端时间戳水印与门店首次坐标审核（Sprint 2 / Task 2.4）

> 状态：滚动契约（Sprint 2 Task 2.4，2026-12-31）。表名/列名以 `V1__init.sql` + `V9__s2_sfa_invoice_extension.sql` 为准；未引入任何高德/百度/腾讯商业地图或逆地理编码 SDK。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串；请求头 `satoken`；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`。

## 0. V9 增量（纯追加）

- 新增 `biz_store_coordinate_submit`（门店首次坐标提报审核表）：
  `id`、`store_id`、`salesman_id`、`lng DECIMAL(10,6)`、`lat DECIMAL(10,6)`、`coordinate_system='gcj02'`、`status`（`PENDING`/`APPROVED`/`REJECTED`）、`audit_by`、`audit_time`、`audit_remark`、`idempotent_key`（唯一）、`create_time`、`update_time`。
- `biz_visit_log` 复用 V1 既有列（`punch_time`、`lng/lat`、`coordinate_system`、`coordinate_source`、`store_lng/store_lat`、`distance_m`、`threshold_m`、`status`、`abnormal_remark`、`audit_by/time/remark`、`photo_url`、`original_photo_url`、`watermarked_at`、`degraded_flag`、`idempotent_key`），不新增列；`photo_url`/`original_photo_url` 存 `ObjectStorageSpi` 对象 key。

## 1. 对象存储 SPI（`common.spi.ObjectStorageSpi`）

```java
public interface ObjectStorageSpi {
    String putObject(String key, byte[] bytes, String contentType);
    byte[] getObject(String key);
}
```

- 默认实现 `LocalDiskObjectStorageImpl`（`common.storage`）：写入 `${app.storage.local-dir:${java.io.tmpdir}/beverage-platform-objects}`；`app.storage.type` 非 `local` 且未配置真实 OSS 时仅 `WARN` 告警并回退本地临时目录。
- **严禁硬编码真实 OSS Secret/密钥**；`key` 必须为相对路径，拒绝空值、绝对路径、`..` 段、反斜杠、冒号等路径穿越，解析后必须位于根目录内，否则 `400 COMMON_400_001`；`getObject` 不存在抛 `404 COMMON_404_001`。
- 打卡水印对象 key：`sfa/visits/{salesmanId}/{storeId}/{punchDate}/{requestUuid}/original.jpg|png`、`sfa/visits/{salesmanId}/{storeId}/{punchDate}/{requestUuid}/watermarked.jpg`（每次上传独立 uuid 子目录，避免同日并发重试互相覆盖留证图片）。

## 2. 配置（`sys_config`，缺失时使用默认值，不新增种子行）

| 配置键 | 默认 | 说明 |
|---|---|---|
| `visit_distance_threshold_m` | `500` | 允许距离阈值（米），V1 已有种子 |
| `sfa_mp_location_mode` | `MANUAL_FALLBACK` | 小程序定位降级模式：`GPS`（仅原生 GPS，拒绝 `MANUAL`）/ `MANUAL_FALLBACK`（允许手动选点降级）/ `APP_ONLY`（禁止小程序手动填点，仅 App 打卡）；非法值按 `MANUAL_FALLBACK` 处理并告警 |

## 3. 门店首次坐标提报与审核锁定

- 门店坐标列沿用 `biz_store.lng`/`biz_store.lat`（`gcj02`，`DECIMAL(10,6)`）；**已锁定坐标严禁通过任何拜访接口覆盖**。
- 提报接口（`SALESMAN`，门店必须 `salesman_id == 当前用户`，否则 `403 SFA_403_001`）：
  - `POST /api/v1/sfa/stores/{storeId}/coordinate-submit`，请求 `{ "lng": 121.550000, "lat": 29.880000 }`；
  - 校验经纬度范围（经度 `[-180,180]`、纬度 `[-90,90]`），缺失/非法 `422 SFA_422_001`；
  - 若门店已存在已锁定坐标（`lng IS NOT NULL AND lat IS NOT NULL`）→ `409 COMMON_409_001`（禁止覆盖）；
  - 幂等键 `store-coord:{storeId}:{salesmanId}:{lng}:{lat}`（唯一冲突幂等返回既有记录）；状态 `PENDING`；返回 `StoreCoordinateSubmitVo`。
  - 同一门店存在 `PENDING` 提报时再次提报不同坐标：仍插入新 PENDING（以幂等键区分），审批通过某一条后其余 PENDING 自动置 `REJECTED`（备注“门店坐标已锁定”）。
- 后台接口（`SALES_MANAGER` / `SUPER_ADMIN`）：
  - `GET /api/v1/admin/sfa/store-coordinates?status=&storeId=`：提报列表（`id DESC`）；
  - `POST /api/v1/admin/sfa/store-coordinates/{id}/approve`：仅 `PENDING` → `APPROVED`；条件更新
    `UPDATE biz_store SET lng=?, lat=?, coordinate_system='gcj02' WHERE id=? AND deleted=0 AND lng IS NULL AND lat IS NULL`，**影响行数必须 == 1**（否则 `409 COMMON_409_001` 并回滚，不覆盖已锁坐标）；写入 `audit_by/time`；同门店其余 PENDING 置 `REJECTED`；
  - `POST /api/v1/admin/sfa/store-coordinates/{id}/reject`：请求 `{ "auditRemark": "..." }`（必填，空白 `400`）；仅 `PENDING` → `REJECTED`。
  - 非 PENDING 审批返回 `409 COMMON_409_001`；提报不存在 `404 SFA_404_001`。

## 4. 拜访打卡（`POST /api/v1/sfa/visits/check-in`，`SALESMAN`）

- `Content-Type: multipart/form-data` 字段：`storeId`（必填）、`lng`/`lat`（必填，`gcj02`，`BigDecimal`）、`coordinateSource`（`GPS` 默认 / `MANUAL`）、`clientType`（`APP` 默认 / `MP_WEIXIN`）、`abnormalReason`（可选，超距/降级必填）、`storeLng`/`storeLat`（可选，仅门店坐标为空时作为首次坐标提报）、`photo`（必填文件，JPEG/PNG）。
- 防越权：当前用户必须为 `SALESMAN` 且 `StoreOwnershipProvider.getSalesmanId(storeId) == 当前登录用户`，否则 `403 SFA_403_001`（门店不存在同样 403）。
- 文件校验：
  - 大小 `0 < bytes.length <= 5 * 1024 * 1024`（5MB），否则 `400 COMMON_400_001`；
  - MIME 仅允许 `image/jpeg`、`image/png`；魔数必须匹配 JPEG `FF D8 FF` 或 PNG `89 50 4E 47 0D 0A 1A 0A`；禁止 SVG/HTML/脚本等恶意内容，否则 `400 COMMON_400_001`；空文件/缺失 `422 SFA_422_002`。
- 坐标与降级：
  - `lng/lat` 缺失或越界 → `422 SFA_422_001`；`coordinate_system` 固定 `gcj02`。
  - 降级：`coordinateSource=MANUAL` 时 `degraded_flag=1`、`abnormalReason` 必填（空白 `400`），且**强制 `PENDING_REVIEW`**；`sfa_mp_location_mode`：
    - `GPS`：拒绝 `MANUAL` → `400 COMMON_400_001`；
    - `MANUAL_FALLBACK`：允许 `MANUAL`（按上款降级处理）；
    - `APP_ONLY`：拒绝 `MANUAL`（尤其小程序端 `clientType=MP_WEIXIN` 纯手填）→ `400 COMMON_400_001`。
  - 距离：`distance_m = Haversine(打卡点, 门店坐标)`（地球半径 6371000m，四舍五入整数米；仅在纯数学工具方法局部使用 `double`，Entity/DTO 禁止 `float/double`）。
  - 门店坐标为空时：
    - 请求必须提供合法 `storeLng/storeLat`，系统自动创建一条 `PENDING` 门店坐标提报（同 §3 幂等键），本次 `biz_visit_log.store_lng/store_lat` 快照提报值，`distance_m` 按提报值计算，拜访状态强制 `PENDING_REVIEW`（等待坐标审核与拜访审核），`abnormal_remark` 自动追加“门店首次坐标待审核”（与用户说明合并）；未提供 `storeLng/storeLat` → `422 SFA_422_001`；
    - 门店坐标已存在时忽略请求中的 `storeLng/storeLat`（不覆盖已锁坐标）。
  - 阈值 `visit_distance_threshold_m`（默认 500）：`distance_m <= threshold` 且非降级且无待审原因 → `status=NORMAL`；`distance_m > threshold` 时必须填写 `abnormalReason`（空白 `400 COMMON_400_001`），否则 `status=PENDING_REVIEW`；`MANUAL` 降级或门店首次坐标待审强制 `PENDING_REVIEW`。
- **后端服务器时间水印**：
  - `punch_time`、`watermarked_at` 一律取后端 `LocalDateTime.now(ZoneId.of("Asia/Shanghai"))`（忽略客户端任何时间字段）；
  - 原始图片字节经 `ObjectStorageSpi.putObject(originalKey, ...)` 落盘；同时用 Java `BufferedImage` + `Graphics2D` 在底部绘制半透明黑底白字水印：`门店名 | 业务员 | yyyy-MM-dd HH:mm:ss | gcj02坐标 | 距门店XX米`；
  - 字体：优先从系统已安装字体中选可显示中文的字体（如 Noto Sans CJK / 文泉驿 / 微软雅黑 / SimSun 等，按 `Font.canDisplay` 判定），**不向仓库提交大字体文件**；容器无中文字体时自动回退系统逻辑字体并改用 ASCII 文本（不抛异常）；重编码 JPEG（质量 0.85），校验水印图字节非空；解码前先用 `ImageReader` 读取真实像素，超过 60,000,000 像素直接拒绝（`400 COMMON_400_001`），大图通过 `ImageReadParam.setSourceSubsampling` 源降采样使水印图最长边 <= 2000px（因此水印图尺寸为降采样后的尺寸，不再与原图一致）；水印区域像素变化校验在内存中的降采样原图与编码前水印图之间比对（不再 `ImageIO.read` 解码输出 JPEG 字节），否则报错；
  - `photo_url` 存水印图 key，`original_photo_url` 存原图 key。
- **同日同店防重**：幂等键 `visit:{salesmanId}:{storeId}:{punchDate}`（`punchDate` 为服务器 Asia/Shanghai 日期 `yyyy-MM-dd`）；`biz_visit_log.idempotent_key` 唯一；重复提交幂等返回既有 `VisitVo`（不重复落盘、不改状态），并发唯一键冲突同样查回既有返回。
- 返回 `VisitVo`：`{ id, salesmanId, storeId, punchTime, lng, lat, coordinateSystem, coordinateSource, storeLng, storeLat, distanceM, thresholdM, status, abnormalReason, auditBy, auditTime, auditRemark, photoUrl, originalPhotoUrl, watermarkedAt, degradedFlag, idempotentKey, createTime }`。

## 5. 查询与审批

- 业务员（`SALESMAN`）：
  - `GET /api/v1/sfa/visits/mine?status=`：仅本人记录（`salesman_id = 当前登录用户`，`punch_time DESC`）；
  - `GET /api/v1/sfa/visits/dashboard`：`{ storeCount, monthVisitCount, pendingReviewCount }`——本人名下门店数（`biz_store.salesman_id = 当前用户 AND deleted=0`）、本月（Asia/Shanghai）拜访数、本人 `PENDING_REVIEW` 数。
- 后台（`SALES_MANAGER` / `SUPER_ADMIN`）：
  - `GET /api/v1/admin/sfa/visits?status=&salesmanId=&storeId=`：全部拜访记录（`punch_time DESC`，最多 500 条）；
  - `POST /api/v1/admin/sfa/visits/{id}/audit`：请求 `{ "status": "APPROVED"|"REJECTED", "auditRemark": "..." }`；仅 `PENDING_REVIEW` 可审批，条件更新 `WHERE id=? AND status='PENDING_REVIEW'` 校验影响行数 == 1，写入 `audit_by/audit_time/audit_remark`；不存在 `404 SFA_404_001`，非法状态 `400 COMMON_400_001`，非待审状态 `409 COMMON_409_001`；重复提交相同目标状态幂等返回当前记录。

## 6. 错误码

复用 `docs/03-ENUMS-AND-ERRORS.md`：`SFA_403_001`（非门店归属业务员）、`SFA_404_001`（拜访/提报不存在）、`SFA_422_001`（坐标缺失/非法/门店坐标为空未提报）、`SFA_422_002`（未上传照片/空文件）、`COMMON_400_001`（文件 MIME/魔数/大小非法、超距无说明、降级无说明、APP_ONLY 拒绝 MANUAL）、`COMMON_409_001`（已锁坐标/状态不允许）、`AUTH_403_001`（角色无权限）。


## 7. 业务员名下门店与代下单选品/报价（Sprint 3 Task 3.3 收口）

- 鉴权：`GET /api/v1/sfa/stores`、`GET /api/v1/sfa/stores/{storeId}/products`、`POST /api/v1/sfa/stores/{storeId}/quote` 仅允许 `SALESMAN` / `SALES_MANAGER` / `SUPER_ADMIN`（其余 `403 AUTH_403_001`）。
- `GET /api/v1/sfa/stores?keyword=&page=1&size=20`：
  - `SALESMAN` 强制仅返回 `biz_store.salesman_id == 当前用户` 的门店；`SALES_MANAGER` / `SUPER_ADMIN` 可查全部未删除门店；
  - `keyword` 模糊匹配 `store_name` / `store_no`；`page` 1~1000000、`size` 1~100，非法 `400 COMMON_400_001`；按 `id DESC`；
  - 响应 `PageResultVo<SfaStoreVo>`：`SfaStoreVo { id, storeNo, storeName, provinceCode, provinceName, cityCode, cityName, address, authStatus, salesmanId, hasCoords, lng, lat }`（`hasCoords = lng/lat 均非空`）。
- `GET /api/v1/sfa/stores/{storeId}/products?categoryId=&keyword=`：
  - 归属口径与列表一致：`SALES_MANAGER` / `SUPER_ADMIN` 可访问任意门店；普通 `SALESMAN` 必须满足门店 `salesman_id == 当前用户`，否则 `403 SFA_403_001`；
  - 复用门店端上架/区域限售过滤与未认证防扒价（未 `APPROVED` 时 `basePrice=null`、`wholesalePriceVisible=false`）；
  - 响应 `StoreSkuVo[]`（与门店端列表字段一致）。
- `POST /api/v1/sfa/stores/{storeId}/quote`：
  - 归属口径同上：管理角色可访问任意门店，普通 `SALESMAN` 非本人归属门店 `403 SFA_403_001`；请求体 `{ "items":[{ "skuId": ..., "qty": ... }] }`；
  - 复用 `ProductPricingFacade.validatePurchaseRules/calculatePrices` 与 `PromoGiftFacade.calculateGifts`，4 级价、区域限售、MOQ/混批、买赠与金额全部由后端重算；未认证门店 `400 STORE_400_001`；区域限售 `422 PRODUCT_422_001`；响应 `QuoteResultVo`。
