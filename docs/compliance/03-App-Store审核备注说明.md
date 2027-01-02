# Apple App Store（B2B 实物商品）审核备注说明

> 适用产品：【公司全称】饮料企业 B2B 整箱订货与分销 App（iOS）
> 版本：V【1.0】｜更新日期：【YYYY-MM-DD】
> 使用说明：本文件包含**中文版**与**英文版**两套可直接粘贴至 App Store Connect「审核备注（Review Notes）」的说明文本，并附演示账号占位与常见审核问题答复。所有【方括号】内容须在提交前替换为真实信息；演示账号须在审核期间保持有效。

---

## 第一部分：中文版（可直接粘贴至 App Store Connect 审核备注）

### 1. 应用定位与交易性质

本 App 是【公司全称】面向小超市、便利店及合作经销门店的 **B2B 整箱饮料订货与业务管理工具**，交易标的为**实体饮料商品（按整箱销售）**，由仓库发货、第三方物流/自有货车配送或门店到仓自提完成线下履约；不涉及任何数字内容、虚拟商品、会员订阅或线上内容服务。

依据 App Store Review Guidelines 中关于实物商品与线下履约的支付规定（3.1.1 相关条款，具体以审核时现行版本为准），本 App **不使用 Apple In-App Purchase（IAP）**，而是通过以下与实物商品线下交付相匹配的支付/结算方式收款：

- 微信支付（App 支付）；
- 支付宝支付（App 支付）；
- 线下对公转账 + 上传银行回单，由财务人工核查到账后核销；
- 月结赊销账期与线下/线上还款（授信额度由服务端管理）。

因此，本 App 内不存在数字商品内购，也不存在规避 IAP 的情形。

### 2. 为何登录后才能查看商品价格（B2B 批发价保护）

本 App 为**授权合作门店专属的 B2B 批发订货系统**，不是面向公众的零售商城：

1. 门店须提交**门头照与营业执照**并经后台资质审核通过后，服务端才返回真实批发价与按门店等级/区域/阶梯计算的专属价；
2. 未登录或资质未审核通过时，接口层对价格字段做脱敏隐藏，以避免批发价格外泄、跨区域串货及非授权主体下单；
3. 登录与门店身份校验是 B2B 交易权限控制的必要环节，可在下方提供的演示主账号中完整体验浏览、选箱、结算、支付、账单与售后流程。

### 3. 演示账号（审核专用，虚构数据）

| 账号类型 | 用途 | 账号（手机号） | 密码 / 验证码 | 可体验功能 |
|---|---|---|---|---|
| 演示门店主账号（`OWNER`） | 已认证合作门店老板 | 【演示门店主账号手机号】 | 【演示密码 / 登录验证码】 | 查看批发价与专属价、整箱下单、微信/支付宝支付或上传对公回单、月结账单与还款、开票申请、整箱退货/破损理赔、子账号管理、账号注销入口 |
| 演示业务员账号（`SALESMAN` / 销售） | 【公司全称】内部业务员 | 【演示业务员账号手机号】 | 【演示密码 / 登录验证码】 | 拜访打卡（原生 GPS + 现拍水印照）、代下单并转发门店老板确认、查看名下门店与客户归属 |

**审核操作建议**：

1. 使用手机号 + 验证码（或上述密码）登录「演示门店主账号」；
2. 首页浏览整箱商品与批发价 → 加入订货单 → 结算页选择微信支付/支付宝支付或"线下对公转账上传回单"（演示环境不会真实扣款）；
3. 「我的 → 账单/还款」查看月结赊销演示账单；「我的 → 发票」查看开票申请；「我的 → 设置 → 账号注销」查看完整注销入口；
4. 切换登录「演示业务员账号」，进入「拜访打卡」体验定位与实时拍照（水印由后端服务器时间合成）。

> 演示账号中的门店、商品、订单、账单、照片及收款信息均为**虚构测试数据**，不含真实个人信息或真实资金；审核期间请保持账号与演示数据有效。如需重置账号，请联系【联系邮箱】或【客服电话】。

### 4. 隐私、权限与合规要点

- **隐私政策**：【隐私政策 URL 待填】；首次启动弹窗征得同意，**同意前不初始化任何第三方 SDK**；
- **定位**：仅业务员在执行「拜访打卡」或门店建档时，一次性获取原生 GPS `gcj02` 坐标用于位置核验，**未集成高德/百度/腾讯等商业地图 SDK**，不做逆地理编码、不做后台持续定位；
- **相机/相册**：用于拍摄或选取门头照、营业执照、打卡照片、对公回单、退货与破损凭证；权限按需动态申请，拒绝后仅对应功能不可用；
- **第三方 SDK**：仅涉及微信开放平台/微信支付、支付宝支付，以及【基础推送/对象存储占位说明，未启用则删除】；**不含第三方广告、统计与用户行为跟踪 SDK**；详见《第三方 SDK 共享清单（模板）》；
- **账号注销**：App 内「我的 → 设置 → 账号注销」提供完整自助入口，支持身份核验、结清提示与注销受理；
- **用户内容**：本 App 不含社交论坛、公开评价发帖等用户公开发布内容功能，不适用 UGC 相关审核要求；
- **出口合规**：当前实现仅使用标准 HTTPS/TLS 传输加密，不含豁免级别以上的加密算法（Export Compliance：`ITSAppUsesNonExemptEncryption = NO`，提交前请按实际打包配置复核）。

### 5. 审核联系

审核过程中如需补充说明、重置演示账号或安排远程演示，请联系：【联系邮箱】｜【客服电话】。

---

## Part 2: English Version (Ready to Paste into App Store Connect Review Notes)

### 1. App Positioning and Nature of Transactions

This app is a **B2B wholesale ordering and field-sales tool** operated by 【公司全称】 for small supermarkets, convenience stores, and authorized retail outlets. All products are **physical beverages sold by the case**, fulfilled offline via warehouse shipment, third-party logistics, our own delivery trucks, or store pickup. The app does **not** offer digital content, virtual goods, subscriptions, or online content services.

In accordance with the App Store Review Guidelines governing the sale of physical goods and services consumed outside the app (see Guideline 3.1.1 and the current version in effect at review time), this app **does not use Apple In-App Purchase (IAP)**. Payments and settlements are processed through the following channels appropriate for physical-goods fulfillment:

- WeChat Pay (App payment);
- Alipay (App payment);
- Offline bank transfer to our corporate account with upload of the payment receipt, manually verified and reconciled by our finance team;
- Monthly credit terms and repayment (credit limits are managed server-side).

Accordingly, there is no digital in-app purchase and no attempt to circumvent IAP.

### 2. Why Sign-In Is Required to View Prices (B2B Wholesale Pricing)

This app is an **authorization-only B2B wholesale channel**, not a public retail storefront:

1. A store must submit a storefront photo and business license and pass backend verification before the server returns real wholesale prices and store-specific tiered/region pricing;
2. For unauthenticated or unverified sessions, price fields are masked at the API layer to prevent wholesale price leakage, cross-region arbitrage, and orders from unauthorized entities;
3. Sign-in and store-identity verification are therefore a necessary access control for B2B pricing. Reviewers can experience the full browse → add to cart → checkout → payment → statement → after-sales flow using the demo owner account below.

### 3. Demo Accounts (For Review Only; Fictional Data)

| Account Type | Purpose | Phone / Login ID | Password / Code | Features to Test |
|---|---|---|---|---|
| Demo Store Owner (`OWNER`) | Verified partner store owner | 【演示门店主账号手机号】 | 【演示密码 / 登录验证码】 | View wholesale prices, case ordering, WeChat Pay / Alipay / offline transfer receipt upload, monthly statements and repayment, invoice request, case returns & damage claims, sub-account management, account deletion entry |
| Demo Salesperson (`SALESMAN` / sales) | Internal field salesperson | 【演示业务员账号手机号】 | 【演示密码 / 登录验证码】 | Visit check-in (native GPS + live camera photo with server-side watermark), assisted order creation and forwarding to the store owner, assigned-store management |

**Suggested review path**:

1. Sign in as the demo store owner using the phone number and verification code (or password) above;
2. Browse case products and wholesale prices → add cases to the order → checkout and choose WeChat Pay / Alipay or "Offline Bank Transfer + Receipt Upload" (no real charge will occur in the demo environment);
3. Open "Me → Statements / Repayment" to view the demo monthly credit statement, "Me → Invoices" for the invoice request, and "Me → Settings → Delete Account" for the complete account deletion flow;
4. Switch to the demo salesperson account and open "Visit Check-in" to test native GPS location and live camera capture (watermark is generated with server time on the backend).

> All stores, products, orders, statements, photos, and payment details in the demo accounts are **fictional test data** containing no real personal information or real funds. Demo accounts will remain active during review. To reset an account, please contact 【联系邮箱】 or 【客服电话】.

### 4. Privacy, Permissions, and Compliance Notes

- **Privacy Policy**: 【隐私政策 URL 待填】. A consent dialog is shown on first launch; **no third-party SDK is initialized before the user consents**.
- **Location**: Native GPS (`gcj02`) is obtained once only when a salesperson starts a visit check-in or when a store location is registered, solely for distance verification. **No commercial map SDK (Amap / Baidu Maps / Tencent Maps) is integrated**; no reverse geocoding and no continuous background location tracking.
- **Camera / Photo Library**: Used to capture or select storefront photos, business licenses, check-in photos, bank transfer receipts, and return/damage evidence. Permissions are requested dynamically on demand; denying a permission only disables the corresponding feature.
- **Third-party SDKs**: Limited to WeChat Open Platform / WeChat Pay and Alipay, plus 【基础推送/对象存储占位说明，未启用则删除 / "none" if not enabled】. **No third-party advertising, analytics, or behavioral tracking SDKs**. See《第三方 SDK 共享清单（模板）》for details.
- **Account Deletion**: A complete self-service entry is available at "Me → Settings → Delete Account", including identity verification, outstanding-balance prompts, and submission handling.
- **User-Generated Content**: The app has no social forum, public reviews, or public posting features; UGC-related guidelines do not apply.
- **Export Compliance**: Only standard HTTPS/TLS transport encryption is used, with no encryption above the exempt level (`ITSAppUsesNonExemptEncryption = NO`; please re-verify against the final build configuration before submission).

### 5. Review Contact

For additional information, demo account resets, or a guided walkthrough, contact 【联系邮箱】 or 【客服电话】.

---

## 附：常见审核问题与标准答复（内部备查）

| 审核关注点 | 答复口径 |
|---|---|
| 是否涉嫌绕开 IAP 销售数字内容？ | 交易标的全部为实物饮料整箱，线下仓库发货/配送/自提；微信支付、支付宝、对公转账均对应实物商品线下履约，不涉及数字内容或服务，不适用 IAP。 |
| 为何强制登录才能看到商品和价格？ | B2B 批发价属授权合作门店专属商业信息，需通过门店营业执照与门头照审核后由服务端开放，未认证状态接口层脱敏隐藏价格；提供审核演示主账号可完整浏览。 |
| 是否收集位置用于广告或追踪？ | 仅业务员拜访打卡与门店建档时一次性获取原生 `gcj02` 坐标，服务端计算与门店的距离；无商业地图 SDK、无逆地理编码、无后台持续定位、无广告/画像用途。 |
| 是否存在 UGC 审核风险？ | 无社交论坛、无公开评价、无用户发帖与评论功能；用户上传图片仅作为资质、打卡、回单与售后凭证供内部业务审核。 |
| 是否有账号注销入口？ | App「我的 → 设置 → 账号注销」，支持自助申请与人工协助，处理规则见隐私政策第六节。 |
| 微信支付/支付宝支付是否涉及密钥或证书泄露？ | 商户私钥、APIv3Key 与证书仅存于服务端环境变量或被 `.gitignore` 忽略的本地目录，客户端不持有密钥，日志不输出明文。 |
