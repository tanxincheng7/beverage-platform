# app-uniapp — 饮料整箱订货客户端（Uni-app Vue 3 + TypeScript + Pinia）

> 任务 3.2a + 3.2b：核心订货闭环 + 剩余全部业务页面（订单详情/收银台/月结赊销与预存款/售后退货与破损仅退款/开票抬头与申请/双角色工作台/SFA 拜访打卡·代下单·推广奖励与提现），并接入 Task 3.2b-1 的移动支持接口。

## 1. 技术栈与兼容性
- `@dcloudio/*`：`3.0.0-alpha-5040120261223001`（Vue 3 编译器 5.41，镜像源可用且一致的发布版本）
- Vue `3.4.21`、Pinia `2.1.7`、Vite `5.2.8`、TypeScript `~5.9.3`、vue-tsc `2.2.10`、Sass `1.77.8`
- Node 24 / pnpm 12 实测通过：`pnpm install --frozen-lockfile`、`pnpm typecheck`、`pnpm build:mp-weixin`、`pnpm build:h5`
- 工程同时兼容 HBuilderX 打开云打包（`manifest.json` 已配置 App 端隐私提示、权限说明、iOS `ITSAppUsesNonExemptEncryption=false`）与微信开发者工具调试：
  - `manifest.json` 的 `mp-weixin.appid` 为**明确占位** `wxREPLACE_BEFORE_UPLOAD`，提审/上传前必须替换为真实企业小程序 AppID，并在微信公众平台配置合法 `https` 业务域名（已移除 `urlCheck: false`，不得依赖开发者工具跳过域名校验上线）；
  - `appid` 为 `__UNI__...` 占位，需在 DCloud 重新获取；`app-plus.modules` 声明原生模块 `Geolocation`、`Camera`、`Payment`（`wxpay` + `alipay`）、`OAuth`（`weixin`），`distribute.sdkConfigs` 中均为 `__REPLACE_*` 占位，发版前替换；**未引入任何高德/百度/腾讯商业地图 SDK，定位仅走原生系统 Geolocation（gcj02）**。

## 2. 常用命令
```bash
pnpm install --frozen-lockfile
pnpm dev:mp-weixin     # 生成 dist/dev/mp-weixin，用微信开发者工具导入
pnpm build:mp-weixin   # 生成 dist/build/mp-weixin
pnpm build:h5          # 生成 dist/build/h5（本地浏览器自查；/api 由 Vite devServer/网关代理）
pnpm typecheck         # vue-tsc --noEmit
```

## 3. 后端地址与配置
- 开发模式默认 App / 微信小程序可用本地 `http://127.0.0.1:8080`；H5 默认同源 `/api`（Vite devServer 代理至本地 8080）。
- **生产构建强制校验**：`MP-WEIXIN` / `APP-PLUS` 生产构建（非 dev）若 `VITE_API_BASE_URL` 为空、指向 `localhost/127.0.0.1` 或非 `https://`，`src/config/index.ts` 启动即 `throw` 硬失败，绝不静默回落到 `127.0.0.1:8080`；构建命令示例：`VITE_API_BASE_URL=https://api.example.com pnpm build:mp-weixin`。H5 生产默认同源 `/api`。
- `VITE_WECHAT_LOGIN_ENABLED`：小程序微信一键登录按钮开关，默认 `false`（不渲染按钮，避免后端 `wechat.auth.enabled=false` 时点出必错 toast）；启用步骤：① 后端配置 `WECHAT_AUTH_ENABLED=true` 并接入真实小程序 AppID/Secret；② 替换 `manifest.json` 小程序 AppID 并在微信公众平台配置合法 HTTPS 域名与隐私协议；③ 构建时注入 `VITE_WECHAT_LOGIN_ENABLED=true` 后重新发版。
- `VITE_SERVICE_PHONE`：平台客服/业务员联系电话（构建时注入），用于「我的 → 一键联系客服/业务员」的 `uni.makePhoneCall`；留空时页面提示未配置，源码不硬编码任何真实手机号。
- 本地联调需在微信开发者工具手动临时勾选“不校验合法域名…”；测试/生产构建与真机必须使用真实 HTTPS 业务域名。

## 4. 分包与页面清单
主包（`pages`）保留高频 tabBar 与核心下单页：
- `pages/index/index` 首页、`pages/category/index` 分类、`pages/cart/index` 购物车、`pages/order/list` 订单列表（Tab + 下拉刷新 + 上拉分页）、`pages/order/confirm` 确认订单（现结/OWNER 赊销 + 真实运费试算）、`pages/product/detail` 商品详情、`pages/mine/index` 双角色工作台、`pages/login/index` 登录、`pages/legal/index` 隐私与合规。

分包（`subPackages`）：
- `subpkg-store`：`register` 门店入驻与认证（门头照/营业执照真实上传 `scene=STORE_CERT`）、`switch` 切换门店、`members` 门店子账号（仅 OWNER 可增/禁/启 STAFF）。
- `subpkg-biz`：`order-detail` 订单详情（模式 A 待确认赊销单 OWNER 确认卡、STAFF 禁用提示、自助秒退/对公已核销引导售后、确认收货、再来一单）、`payment` 支付收银台（App 微信/支付宝、小程序仅微信 JSAPI + 对公回单、H5 仅对公回单）、`credit` 月结赊销与预存款（仅 OWNER，额度卡实心 `#0A72E0`/冻结逾期 `#E5484D`、账单明细、授信/预存流水、线上/线下还款）、`return-create` / `return-list` / `return-detail` 售后退货与破损仅退款（RETURN_GOODS 仅已出库单；DAMAGE_REFUND 相机现拍强制上传 `scene=RETURN_DAMAGE` 且硬禁 RETURN_GIFT；破门槛赠品二选一；待审核可撤回与赠品欠款提示）、`invoice` / `invoice-create` / `invoice-detail` 开票抬头与申请（企业税号/开户行必填校验、专票完整信息校验、抬头快照与 RED_FLUSHED 红冲徽章）。
- `subpkg-sfa`：`visit` 拜访打卡（名下门店列表搜索选择、原生 `gcj02` 定位、相机现拍、multipart 提交、超距异常说明弹窗、MANUAL 降级、APP_ONLY 引导 App、首次坐标提报与历史记录）、`assisted-order` 模式 A 代下单（名下门店选择、商品搜索/步进器、后端报价预览、生成待确认订单与分享卡片/`onShareAppMessage`/复制令牌）、`commission` 推广奖励与提现（负余额红色「待追偿」、直推/间推团队、奖励流水、前端防重 requestNo 的银行卡提现与提现记录）。

## 5. 隐私与合规
- 除纯政策阅读页 `pages/legal/index` 外，所有业务页面均渲染 `PrivacyGate` 隐私政策弹窗：同意前所有业务请求在 `src/utils/request.ts`、`src/utils/upload.ts` 被阻断；定位、相机现拍、微信登录、支付 SDK 调起前均再次校验 `isPrivacyAccepted()`，不初始化任何统计/推送/商业地图 SDK。
- `manifest.json` 关闭 uni 统计（`uniStatistics.enable=false`），未引入任何商业地图 SDK；定位仅使用原生 `uni.getLocation({ type: 'gcj02' })`（SFA 打卡经 `uni.getLocation`/`wx.getLocation` 原生能力，H5 仅允许手动填写 gcj02 坐标并提示前往 App/小程序打卡）；`app-plus.modules` 仅声明原生 `Geolocation`、`Camera`、`Payment`、`OAuth`。
- 图片上传统一走 `uni.uploadFile` multipart（`satoken` 头 + 隐私前置校验 + json-bigint 解析）：`STORE_CERT`、`PAYMENT_PROOF`、`RETURN_DAMAGE`。
- 金额全链路字符串处理（`src/utils/money.ts` 分位算术，无 `parseFloat`），不使用 `linear-gradient`，所有金额/数量/单号使用 `.num`/`.num-money`。

## 6. 已接入的收口接口与剩余说明
- **业务员名下门店列表已接入**：`GET /api/v1/sfa/stores`（SALESMAN 强制仅本人名下门店，关键词分页，含 `hasCoords`/省市/认证状态）；拜访打卡与模式 A 代下单页已改为列表选择/搜索归属门店，不再手输 19 位门店 ID。
- **代下单选品与报价已接入**：`GET /api/v1/sfa/stores/{storeId}/products` 与 `POST /api/v1/sfa/stores/{storeId}/quote`（强校验门店归属、复用区域限售/4 级价/买赠/未认证防扒价）；模式 A 代下单页支持搜索选品、步进器加购与后端实时报价预览，提交仍由后端重算。
- **受控文件预览接口已提供**：`GET /api/v1/files/preview?key=...` 需登录并按记录归属校验（门店成员/拜访业务员本人，未命中统一 403）；App 当前上传后使用本地临时预览，历史凭证展示对象 key，可按需接入该接口做受控回显。
- 其余仍未开放能力：**门店端业务员联系电话接口缺失**（「联系客服/业务员」使用构建期注入的 `VITE_SERVICE_PHONE`，未配置时如实提示）、**模式 A 待确认订单 shareToken 需由业务员分享**、**重新提交门店认证审核接口缺失**、**预存款充值/扣款管理接口未面向门店开放**。
