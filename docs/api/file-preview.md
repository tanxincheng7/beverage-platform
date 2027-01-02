# docs/api/file-preview.md — 后台安全文件预览/下载 + 移动端受控图片上传（Sprint 3）

> 模块：`common.storage`（`AdminFilePreviewController` / `SecureFilePreviewService` / `FileUploadController` / `FileUploadService` / `FileUploadScene`），仅依赖 `ObjectStorageSpi` 与 `common`，不引用任何业务模块内部类。
> 背景：SFA 水印图（`sfa/visits/...`）、电子发票 PDF（`invoice/...`）、门店门头照/执照、对公回单、售后凭证、签收单等均以对象存储 key 落库，前端不能直接拼接地址访问，统一经本接口鉴权读取；移动端图片上传走受控上传接口生成服务端 key。

## 1. `GET /api/v1/admin/files/preview?key={objectKey}`

- 鉴权：登录 + `@SaCheckRole({"SUPER_ADMIN","ADMIN","FINANCE","WAREHOUSE","SALES_MANAGER"}, OR)`，并按对象前缀执行**最小角色矩阵**（前缀不匹配的角色返回 `403 AUTH_403_001`）：

| 对象前缀 | 允许读取角色 |
|---|---|
| `invoice/` | `SUPER_ADMIN` / `ADMIN` / `FINANCE` |
| `payment/` | `SUPER_ADMIN` / `ADMIN` / `FINANCE` |
| `sfa/visits/` | `SUPER_ADMIN` / `ADMIN` / `SALES_MANAGER` |
| `store/` | `SUPER_ADMIN` / `ADMIN` / `SALES_MANAGER` / `FINANCE` |
| `return/` | `SUPER_ADMIN` / `ADMIN` / `WAREHOUSE` / `FINANCE` |
| `delivery/` | `SUPER_ADMIN` / `ADMIN` / `WAREHOUSE` / `FINANCE` |

- 未登录 `401 AUTH_401_001`；普通门店账号（`STORE_OWNER`/`STORE_STAFF` 等）403 `AUTH_403_001`。
- 响应：成功直接返回文件字节流（不包裹 `ApiResult`），状态码 200，响应头：
  - `Content-Type`：按扩展名白名单映射（`.jpg/.jpeg` → `image/jpeg`，`.png` → `image/png`，`.webp` → `image/webp`，`.pdf` → `application/pdf`）；
  - `X-Content-Type-Options: nosniff`（强制，禁止浏览器 MIME 嗅探）；
  - `Content-Disposition`：图片（`.jpg/.jpeg/.png/.webp`）为 `inline` 预览；PDF 及其他一律 `attachment` 下载（前端通过 Blob 自行生成预览）；
  - `Cache-Control: no-store`。
- **key 白名单校验**（任一不满足 → 400 `COMMON_400_001`，错误响应仍为 `ApiResult` JSON）：
  1. 非空、长度 ≤255、无首尾空白，仅允许 `[A-Za-z0-9/_.-]` 且以字母/数字开头（拒绝 `\`、`:`、`%`、空白、引号、控制字符与 URL 编码绕过）；
  2. 禁止前导 `/`、空段（`//`、结尾 `/`）、`.` 段与 `..` 段，禁止路径穿越与绝对路径；
  3. **前缀白名单**（仅业务对象前缀）：`sfa/visits/`、`invoice/`、`store/`、`payment/`、`return/`、`delivery/`；
  4. **扩展名白名单**：仅 `.jpg`、`.jpeg`、`.png`、`.webp`、`.pdf`（大小写不敏感）；`.html`、`.svg`、`.xml`、`.yml`、`.exe` 等一律拒绝；
  5. 读取仍经 `ObjectStorageSpi.getObject`，复用 `LocalDiskObjectStorageImpl` 的 `resolveSafe/normalizeKey` 路径穿越防护（双重校验）；对象不存在 → 404 `COMMON_404_001`。
- 说明：`https://...` 外链或 `oss://...` 非对象 key 不在本接口处理范围；前端仅对以业务前缀开头的对象 key 调用本接口，外链图片可直接展示。

## 2. `POST /api/v1/files/upload`（受控图片上传，移动端支持）

- 鉴权：登录即可（Sa-Token 全局拦截，未登录 `401 AUTH_401_001`）。
- 请求：`multipart/form-data`，字段 `file`（文件） + `scene`（枚举，必填）：
  - `STORE_CERT` → 前缀 `store/`
  - `PAYMENT_PROOF` → 前缀 `payment/`
  - `RETURN_DAMAGE` → 前缀 `return/`
  - `DELIVERY_PROOF` → 前缀 `delivery/`
- 严格校验（失败 `400 COMMON_400_001`）：
  - `scene` 缺失/非法；文件缺失/空文件；大小 > 5MB；
  - MIME 仅允许 `image/jpeg`、`image/png`、`image/webp`（拒绝 SVG/HTML/JS/PDF 等）；
  - **文件魔数必须与 MIME 一致**：JPEG `FF D8 FF`、PNG `89 50 4E 47 0D 0A 1A 0A`、WEBP `RIFF....WEBP`。
- 对象 key 完全由服务端生成：`{scene 前缀}{yyyyMMdd}/{UUID 无横线}{按魔数确定的扩展名}`（忽略客户端文件名，禁止前端自定义目录/文件名/路径穿越），经 `ObjectStorageSpi.putObject` 存储。
- 响应 `data`：`{ "key": "store/20270102/xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.jpg" }`；前端展示/回传该 key。说明：本任务受控上传只负责生成安全 key；`/api/v1/admin/files/preview` 仅对后台角色开放（见 §1 角色矩阵），门店账号暂不能调用该后台预览接口展示自己上传的凭证图，门店侧受控只读/签名预览能力待在后续任务补齐。

## 3. 前端调用约定（admin-web / app-uniapp）

- `admin-web`：`src/utils/secureFile.ts` 提供 `isDirectImageUrl(value)`、`isPreviewableObjectKey(value)`、`fetchSecureBlob(key)`（axios `responseType: 'blob'` 自动携带 `satoken` 请求头）、`openSecurePreview(key, options)`（弹窗内创建 `URL.createObjectURL(blob)`，关闭时 `revokeObjectURL` 释放）。
- 严禁使用不带 Token 的 `<img src="/api/v1/admin/files/preview?key=...">` / `<a href>` 直连（Sa-Token 从请求头 `satoken` 读取令牌，裸标签不会携带）。


## 4. `GET /api/v1/files/preview?key={objectKey}`（门店/业务员端受控预览，Sprint 3 Task 3.3）

- 鉴权：登录即可（未登录 `401 AUTH_401_001`），但必须通过**数据库记录归属校验**，严禁“登录即可查看任意 key”。
- key 白名单/扩展名/路径穿越校验完全复用 `SecureFilePreviewService`：非法 key 一律 `400 COMMON_400_001`；对象不存在或未命中归属返回 `403 AUTH_403_001`（统一 403 防枚举并记录安全告警日志，仅记录 userId 与前缀，不记录完整 key）。
- 归属矩阵：
  - `store/`：`biz_store.storefront_url / license_url` 所属门店的启用成员（`biz_store_member.status='ENABLED'`）；
  - `payment/`：`biz_payment_record.receipt_urls` 或 `biz_credit_repayment.receipt_urls`（JSON 数组精确匹配）所属门店的启用成员；
  - `return/`：`biz_return_order.evidence_images` 或 `biz_return_item.image_urls` 所属退货单门店的启用成员；
  - `invoice/`：`biz_invoice_request.invoice_pdf_url` 所属开票申请门店的启用成员；
  - `delivery/`：`biz_order.delivery_proof_url` 所属订单门店的启用成员；
  - `sfa/visits/`：`biz_visit_log.photo_url / original_photo_url` 且 `salesman_id == 当前用户`；
  - 其余前缀或未命中归属记录一律 `403 AUTH_403_001`。
- 响应头与后台预览一致：按扩展名白名单设置 `Content-Type`、`X-Content-Type-Options: nosniff`、`Cache-Control: no-store`；图片 `inline`、PDF `attachment`。
