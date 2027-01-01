# docs/api/invoice-and-export.md — invoice 发票抬头/开票申请与 5 张标准 Excel 导出（Sprint 2 / Task 2.4）

> 状态：滚动契约（Sprint 2 Task 2.4，2026-12-31）。表名/列名以 `V1__init.sql` + `V9__s2_sfa_invoice_extension.sql` 为准。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串；请求头 `satoken`；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`。

## 0. V9 增量（纯追加）

- `biz_invoice_request` 新增 `reject_reason VARCHAR(255) NULL COMMENT '财务驳回原因'`。
- **业务状态扩展（Sprint 2 红队二轮修复，纯代码复用既有 `status VARCHAR(16)` 列，不改 V1~V10）**：`InvoiceRequestStatus` 新增 `RED_FLUSHED`（已录入红字发票红冲，终态）；`biz_invoice_request.reject_reason` 复用记录红冲审计文本 `RED_FLUSH redInvoiceNo={红字发票号} reason={原因}`，`handle_by/handle_time` 记录红冲操作人与时间。
- 新增 `biz_invoice_request_order`（开票申请-订单关联与首次开票锁）：
  `id`、`request_id`、`order_id`、`store_id`、`invoiced_amount DECIMAL(12,2)`、`create_time`；`UNIQUE KEY uk_invoice_request_order (order_id)`。
  - 有效申请（`SUBMITTED`/`PROCESSING`/`ISSUED`）持有该订单行；`REJECTED` 时在驳回事务内删除对应关联行以释放订单允许重新申请，`RED_FLUSHED` 时在红冲事务内删除对应关联行释放订单；`UNIQUE(order_id)` 保证并发/重复包含同一订单的申请恰 1 笔成功，其余 `409 INVOICE_409_001`。
- **金额口径说明（以真实 DDL 为准）**：任务书所称 `order.payable_amount` 在 V1 `biz_order` 中不存在同名列；实际应付总额列为 `total_amount`（`= goods_amount + freight_amount`，见 V1 注释与下单重算逻辑）。因此本契约后端重算公式为：
  `invoiced_amount = order.total_amount - order.refunded_amount`（应付总额 - 已退款金额），且必须 `> 0.00`；`biz_invoice_request.total_amount = Σ invoiced_amount`（`HALF_UP` 保留 2 位）。

## 0.1 V11 增量（Sprint 2 封板前 M4 修复，纯追加，不改 V1~V10）

- `biz_invoice_request` 新增 `title_snapshot JSON NULL`（提交申请时的抬头完整快照：`titleType/titleName/taxNo/bankName/bankAccount/address/phone/email`）。
- `biz_invoice_request` 新增 `red_invoice_no VARCHAR(64) NULL`（财务红冲时写入的红字发票号码）。
- 唯一约束：`UNIQUE KEY uk_invoice_no (invoice_no)`、`UNIQUE KEY uk_red_invoice_no (red_invoice_no)`（MySQL 8 允许多个 `NULL`）。
  - `issue` 使用已被占用的蓝字 `invoiceNo` → `409 INVOICE_409_001`（提示发票号已被使用），状态保持 `PROCESSING`；
  - `red-flush` 使用已被占用的 `redInvoiceNo` → `409 INVOICE_409_001`（提示红字发票号已被使用），状态保持 `ISSUED`。
- 抬头冻结与快照：提交申请时把抬头完整信息落入 `title_snapshot`（`InvoiceRequestVo.titleSnapshot` 以 JSON 对象透出）；存在 `SUBMITTED`/`PROCESSING` 申请引用某抬头时，门店 `PUT`/`DELETE` 该抬头返回 `409 INVOICE_409_001`（提示存在开票中申请暂不可修改/删除）；之后抬头修改不影响已提交申请的历史快照。
- 孤儿 PDF 清理：`issue` 上传 PDF 后若 `markIssued` 落库失败（如并发退货/唯一键冲突 `409`），立即调用 `ObjectStorageSpi.deleteObject(key)` 删除刚上传的孤儿文件（删除异常仅 WARN，不覆盖原始业务异常）；`deleteObject` 对不存在对象幂等成功，路径穿越校验与 `putObject/getObject` 一致。

## 1. 发票抬头（`biz_invoice_title`，门店端）

鉴权：store context 一律取 `StoreContextProvider.currentStoreContext()`（服务端鉴权上下文），`storeId = ctx.currentStoreId()`；跨门店按 ID 访问一律 `403 AUTH_403_001`（防 IDOR）；不存在 `404 INVOICE_404_001`。

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| `GET` | `/api/v1/store/invoice-titles` | `@RequireStoreMember` | 当前门店抬头列表（`is_default DESC, id DESC`） |
| `POST` | `/api/v1/store/invoice-titles` | `@RequireStoreOwner` | 新增抬头（`store_id=currentStoreId`, `user_id=当前登录用户`） |
| `PUT` | `/api/v1/store/invoice-titles/{id}` | `@RequireStoreOwner` | 修改抬头（归属当前门店校验，否则 `403 AUTH_403_001`）；存在 `SUBMITTED`/`PROCESSING` 开票申请引用该抬头 → `409 INVOICE_409_001` |
| `DELETE` | `/api/v1/store/invoice-titles/{id}` | `@RequireStoreOwner` | 逻辑删除（`@TableLogic deleted=1`）；存在 `SUBMITTED`/`PROCESSING` 开票申请引用该抬头 → `409 INVOICE_409_001` |

`InvoiceTitleRequest`：`{ titleType: "ENTERPRISE"|"PERSONAL", titleName, taxNo?, bankName?, bankAccount?, address?, phone?, email?, isDefault? }`。

校验规则（失败 `422 INVOICE_422_001`）：
- `titleType=ENTERPRISE`：`titleName` 非空且 `taxNo` 必填（15~20 位字母数字）；`PERSONAL`：`titleName` 非空，`taxNo` 可空。
- `isDefault=1` 时同门店其他抬头清空默认标记（同事务）。
- `InvoiceTitleVo`：`{ id, storeId, userId, titleType, titleName, taxNo, bankName, bankAccount, address, phone, email, isDefault, status, createTime, updateTime }`。

## 2. 开票申请（`biz_invoice_request` + `biz_invoice_request_order`，门店端）

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| `POST` | `/api/v1/store/invoice-requests` | `@RequireStoreOwner` | 提交开票申请 |
| `GET` | `/api/v1/store/invoice-requests` | `@RequireStoreOwner` | 本店申请列表（`id DESC`） |
| `GET` | `/api/v1/store/invoice-requests/{id}` | `@RequireStoreOwner` | 申请详情（跨店 `403 AUTH_403_001`） |

`InvoiceRequestCreate`：`{ titleId, orderIds: [..], invoiceType: "NORMAL"|"SPECIAL", remark?, totalAmount? }`；**后端完全忽略前端传入的 `totalAmount`**。

事务内处理：
1. 取 `StoreContext`（当前门店 + 当前用户），校验 `titleId` 存在且 `title.store_id == currentStoreId`（否则跨店 `403`，不存在 `404 INVOICE_404_001`）。
2. `invoiceType=SPECIAL` 时抬头必须为 `ENTERPRISE` 且 `taxNo`、`bankName`、`bankAccount`、`address`、`phone` 全部非空，否则 `422 INVOICE_422_001`。
3. `orderIds` 去重非空；逐单查询 `biz_order`：
   - 不存在或 `store_id != currentStoreId` → `403 AUTH_403_001`（跨店选单）；
   - 允许开票状态：`PAID_WAIT_PICK`/`PICKING`/`SHIPPED`/`RECEIVED`/`COMPLETED`（已支付或已出库）；其他状态或 `total_amount - refunded_amount <= 0` → `422 INVOICE_422_001`；
   - `invoiced_amount = total_amount - refunded_amount`（后端重算，`HALF_UP` 2 位）。
4. 幂等键 `invoice:{orderIdsHash}`（`orderIds` 升序去重后 SHA-256 十六进制，`invoice:` + 64 位 = 72 字符）写入 `biz_invoice_request.idempotent_key`；`request_no = "INV" + id`；状态初始 `SUBMITTED`。
5. 逐单插入 `biz_invoice_request_order`（`UNIQUE(order_id)`）；任一唯一键冲突（订单已存在于有效申请）或 `biz_invoice_request.idempotent_key` 冲突 → 整个事务回滚并返回 `409 INVOICE_409_001`（**重复提交同一订单不会成功第二笔**）。
6. 返回 `InvoiceRequestVo`：`{ id, requestNo, storeId, userId, titleId, orderIds, totalAmount, invoiceType, status, invoiceNo, invoicePdfUrl, rejectReason, handleBy, handleTime, remark, createTime, redInvoiceNo, titleSnapshot }`（`titleSnapshot` 为提交时抬头完整快照 JSON 对象）。

## 3. 财务审核（`SUPER_ADMIN` / `FINANCE`）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/v1/admin/invoice-requests?status=&storeId=` | 申请列表（`id DESC`） |
| `GET` | `/api/v1/admin/invoice-requests/{id}` | 申请详情（不存在 `404 INVOICE_404_001`） |
| `POST` | `/api/v1/admin/invoice-requests/{id}/process` | `SUBMITTED → PROCESSING`（幂等：已 `PROCESSING` 返回既有；其他状态 `409 INVOICE_409_001`）；事务内按 `order_id` 升序 `FOR UPDATE` 锁定关联订单并重算当前净可开票额 `SUM(total_amount - refunded_amount)`，若小于申请快照金额、订单失效/全退则 `409 INVOICE_409_001`（要求财务驳回让门店重提） |
| `POST` | `/api/v1/admin/invoice-requests/{id}/issue` | `multipart/form-data`：`invoiceNo`（必填）+ `file`（电子发票 PDF）；仅 `PROCESSING` 允许 → `ISSUED` |
| `POST` | `/api/v1/admin/invoice-requests/{id}/reject` | 请求 `{ "reason": "..." }`（必填，空白 `400`）；仅 `SUBMITTED`/`PROCESSING` → `REJECTED`，写入 `reject_reason` 并删除 `biz_invoice_request_order` 释放订单；同时将已驳回申请 `idempotent_key` 追加 `:R{id}` 释放批量幂等键，允许同批订单重新提交 |
| `POST` | `/api/v1/admin/invoices/{id}/red-flush` | 请求 `{ "redInvoiceNo": "红字发票号码", "reason": "红冲原因" }`（均必填，空白/超长 `400`；`redInvoiceNo <= 64`、`reason <= 255`）；仅 `ISSUED` → `RED_FLUSHED`（CAS 条件 `WHERE id=? AND status='ISSUED'` 校验 `affected==1`，否则 `409 INVOICE_409_001`，重复红冲同样 `409`）；同事务删除 `biz_invoice_request_order` 释放订单占用并追加 `idempotent_key='...:RED{id}'`；`reject_reason` 存 `RED_FLUSH redInvoiceNo=... reason=...` 结构化审计（超 255 字符按前缀优先截断，保证红字发票号完整保留，必要时请精简原因），同时写入 `red_invoice_no`（全局唯一 `uk_red_invoice_no`，重复 `409 INVOICE_409_001`），`handle_by/handle_time` 记录红冲操作人/时间；非 `SUPER_ADMIN/FINANCE` 返回 `403 AUTH_403_001` |

- PDF 校验：文件非空、大小 `<= 10MB`、MIME `application/pdf`、魔数必须以 `%PDF-` 开头，否则 `400 COMMON_400_001`；经 `ObjectStorageSpi.putObject("invoice/{requestId}/{uuid}.pdf", bytes, "application/pdf")` 落盘，`invoice_pdf_url` 存对象 key；`invoice_no` 必填（空白 `400`、`>64` 字符 `400`），全局唯一（`uk_invoice_no`，重复 `409 INVOICE_409_001` 并删除刚上传的 PDF）。`ISSUED` 落库短事务 `markIssued` 同样锁定关联订单并重算净可开票额，若净额下降/订单全退/状态变化/发票号重复则 `409 INVOICE_409_001` 且状态保持 `PROCESSING`，同时补偿删除刚上传的孤儿 PDF（`ObjectStorageSpi.deleteObject`）。
- 反向保护：订单存在于 `SUBMITTED`/`PROCESSING`/`ISSUED` 有效开票申请时，`Order` 退货提交/审核通过均 `409 RETURN_409_001`（提示：待开票 `SUBMITTED`/`PROCESSING` 请财务驳回，已开票 `ISSUED` 请财务先录入红字发票执行红冲 `POST /api/v1/admin/invoices/{id}/red-flush` 释放订单占用后再申请售后，严守“已开蓝票未红冲不得退款/重开”的财税合规）。
- 状态更新全部使用条件 `UPDATE ... WHERE id=? AND status=?` 并校验影响行数 == 1；`ISSUED`（除 `red-flush` 红冲外）/`REJECTED`/`RED_FLUSHED` 为终态，再操作 `409 INVOICE_409_001`。
- 财务角色非授权角色调用返回 `403 AUTH_403_001`。

## 4. 5 张标准 Excel 导出

- 选型：`org.apache.poi:poi-ooxml`（`SXSSFWorkbook` 流式写出，避免与 Boot 4.1/Jackson 3 的额外 Excel 依赖冲突；不引入任何第三方商业字体/地图 SDK）。
- 所有端点：`@SaCheckRole` 角色校验；参数 `startDate`、`endDate`（`yyyy-MM-dd`，必填，`startDate <= endDate`），**时间跨度 <= 93 天**（`ChronoUnit.DAYS.between(start,end) > 93` → `400 COMMON_400_001`）；查询 `LIMIT 50001`，超过 **50,000 行** → `400 COMMON_400_001`。
- 响应：`Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`；`Content-Disposition: attachment; filename=<name>.xlsx`；首行表头加粗。
- **公式注入防护**：所有字符串单元格若首字符为 `=`、`+`、`-`、`@`、`\t`、`\r`，写入前强制前置单引号 `'`（例如 `=cmd|'/C calc'!A0` → `'=cmd|'/C calc'!A0`）。
- **脱敏**：手机号使用 `MaskUtils.maskPhone`（`138****0000`）；银行卡号使用 `MaskUtils.maskBankCard`（`6222********1234`）。订单导出的收货/联系人手机号：仅 `SUPER_ADMIN` 可看明文，其余角色（`ADMIN`/`FINANCE`/`WAREHOUSE`）一律脱敏；佣金打款明细的银行卡号对所有角色一律掩码（即使库中已脱敏也再次按掩码输出）。

| # | 端点 | 允许角色 | 数据源与列 |
|---|---|---|---|
| 1 | `GET /api/v1/admin/exports/orders` | `SUPER_ADMIN` / `ADMIN` / `FINANCE` / `WAREHOUSE` | `biz_order`（`create_time` 区间，`deleted=0`）：订单号、门店名称、收货人、收货电话（按角色脱敏）、订单状态、结算方式、支付渠道、商品金额、运费、应付总额、已付金额、已退金额、下单时间、出库时间、备注（公式注入转义） |
| 2 | `GET /api/v1/admin/exports/warehouse-outbound` | `SUPER_ADMIN` / `ADMIN` / `WAREHOUSE` | `biz_order` + `biz_order_item` + `biz_warehouse`（订单 `shipped_time` 区间且 `warehouse_id` 非空）：仓库名称、订单号、门店名称、出库时间、商品名称、明细类型、箱数、单价、行金额、收货人、收货电话（按角色脱敏） |
| 3 | `GET /api/v1/admin/exports/store-monthly-statement` | `SUPER_ADMIN` / `FINANCE` | `biz_order`（`create_time` 区间，`deleted=0`，按门店 + `DATE_FORMAT(create_time,'%Y-%m')` 分组）：门店名称、账期月、订单数、商品金额合计、运费合计、应付总额合计、已付金额合计、已退金额合计、净额合计（`total_amount - refunded_amount`） |
| 4 | `GET /api/v1/admin/exports/credit-overdue-aging` | `SUPER_ADMIN` / `FINANCE` | `biz_credit_bill` + `biz_store`（`create_time` 区间，`deleted=0` 且 `unpaid_amount > 0` 且 `DATEDIFF(CURDATE(), due_date) > 0`）：门店名称、账单号、账期月、到期日、逾期天数、账龄分桶、未还金额、账单状态；分桶严格按 `1-30天`（1~30）、`31-60天`（31~60）、`61-90天`（61~90）、`>90天`（>90） |
| 5 | `GET /api/v1/admin/exports/commission-payouts` | `SUPER_ADMIN` / `FINANCE` | `biz_commission_withdraw`（`status='PAID'` 且 `paid_time` 区间）：提现单号、推广员用户ID、金额、收款户名、开户行、银行卡号（掩码）、打款时间、打款凭证号、回单图、审核人、备注 |

- 8 个端点参数校验/角色失败/跨度超限等均返回 JSON `ApiResult` 错误（同其他接口），权限失败 `403 AUTH_403_001`。
