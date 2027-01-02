# docs/api/file-preview.md — 后台安全文件预览/下载（Sprint 3 Task 3.1c，只读）

> 模块：`common.storage`（`AdminFilePreviewController` / `SecureFilePreviewService`），仅依赖 `ObjectStorageSpi`，不引用任何业务模块内部类。
> 背景：SFA 水印图（`sfa/visits/...`）、电子发票 PDF（`invoice/...`）、门店门头照/执照、对公回单、售后凭证、签收单等均以对象存储 key 落库，前端不能直接拼接地址访问，统一经本接口鉴权读取。

## 1. `GET /api/v1/admin/files/preview?key={objectKey}`

- 鉴权：`@SaCheckRole({"SUPER_ADMIN","ADMIN","FINANCE","WAREHOUSE","SALES_MANAGER"}, OR)`；未登录 401 `AUTH_401_001`，普通门店账号（`STORE_OWNER`/`STORE_STAFF` 等）403 `AUTH_403_001`。
- 响应：成功直接返回文件字节流（不包裹 `ApiResult`），状态码 200，响应头：
  - `Content-Type`：按扩展名白名单映射（`.jpg/.jpeg` → `image/jpeg`，`.png` → `image/png`，`.webp` → `image/webp`，`.pdf` → `application/pdf`）；
  - `X-Content-Type-Options: nosniff`（强制，禁止浏览器 MIME 嗅探）；
  - `Content-Disposition`：图片（`.jpg/.jpeg/.png/.webp`）为 `inline` 预览；PDF 及其他一律 `attachment` 下载（前端通过 Blob 自行生成预览）；
  - `Cache-Control: no-store`。
- **key 白名单校验**（任一不满足 → 400 `COMMON_400_001`，错误响应仍为 `ApiResult` JSON）：
  1. 非空、长度 ≤255、无首尾空白，仅允许 `[A-Za-z0-9/_.-]` 且以字母/数字开头（拒绝 `\`、`:`、`%`、空白、引号、控制字符与 URL 编码绕过）；
  2. 禁止前导 `/`、空段（`//`、结尾 `/`）、`.` 段与 `..` 段，禁止路径穿越与绝对路径；
  3. **前缀白名单**（仅业务对象前缀）：`sfa/visits/`、`invoice/`、`store/`、`payment/`、`return/`、`delivery/`（`sfa/visits/` 与 `invoice/` 为后端真实生成前缀，其余为后台业务上传对象前缀）；
  4. **扩展名白名单**：仅 `.jpg`、`.jpeg`、`.png`、`.webp`、`.pdf`（大小写不敏感）；`.html`、`.svg`、`.xml`、`.yml`、`.exe` 等一律拒绝；
  5. 读取仍经 `ObjectStorageSpi.getObject`，复用 `LocalDiskObjectStorageImpl` 的 `resolveSafe/normalizeKey` 路径穿越防护（双重校验）；对象不存在 → 404 `COMMON_404_001`。
- 说明：`https://...` 外链或 `oss://...` 非对象 key 不在本接口处理范围；前端仅对以业务前缀开头的对象 key 调用本接口，外链图片可直接展示。

## 2. 前端调用约定（admin-web）

- `src/utils/secureFile.ts` 提供：`isDirectImageUrl(value)`、`isPreviewableObjectKey(value)`、`fetchSecureBlob(key)`（axios `responseType: 'blob'` 自动携带 `satoken` 请求头）、`openSecurePreview(key, options)`（弹窗内创建 `URL.createObjectURL(blob)`，关闭时 `revokeObjectURL` 释放）。
- 严禁使用不带 Token 的 `<img src="/api/v1/admin/files/preview?key=...">` / `<a href>` 直连（Sa-Token 从请求头 `satoken` 读取令牌，裸标签不会携带）。
