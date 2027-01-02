# app-uniapp — 饮料整箱订货客户端（Uni-app Vue 3 + TypeScript + Pinia）

> 任务 3.2a + 3.2b：核心订货闭环 + 剩余全部业务页面（订单详情/收银台/月结赊销与预存款/售后退货与破损仅退款/开票抬头与申请/双角色工作台/SFA 拜访打卡·代下单·推广奖励与提现），并接入 Task 3.2b-1 的移动支持接口。

## 1. 技术栈与兼容性
- `@dcloudio/*`：`3.0.0-alpha-5040120261223001`（Vue 3 编译器 5.41，镜像源可用且一致的发布版本）
- Vue `3.4.21`、Pinia `2.1.7`、Vite `5.2.8`、TypeScript `~5.9.3`、vue-tsc `2.2.10`、Sass `1.77.8`
- Node 24 / pnpm 12 实测通过：`pnpm install --frozen-lockfile`、`pnpm typecheck`、`pnpm build:mp-weixin`、`pnpm build:h5`
- 工程同时兼容 HBuilderX 打开云打包（`manifest.json` 已配置 App 端隐私提示、权限说明、iOS `ITSAppUsesNonExemptEncryption=false`）与微信开发者工具调试：`manifest.json` 的 `mp-weixin.appid` 为占位 `touristappid`（游客模式），云打包/真机预览前请替换为自有真实 AppID；`appid` 为 `__UNI__...` 占位，需在 DCloud 重新获取。

## 2. 常用命令
```bash
pnpm install --frozen-lockfile
pnpm dev:mp-weixin     # 生成 dist/dev/mp-weixin，用微信开发者工具导入
pnpm build:mp-weixin   # 生成 dist/build/mp-weixin
pnpm build:h5          # 生成 dist/build/h5（本地浏览器自查；/api 由 Vite devServer/网关代理）
pnpm typecheck         # vue-tsc --noEmit
```

## 3. 后端地址与配置
- 默认 App / 微信小程序直连本地 `http://127.0.0.1:8080`；H5 默认同源 `/api`（Vite devServer 代理至本地 8080）。
- 真机/测试环境通过构建环境变量 `VITE_API_BASE_URL` 覆盖，参考 `.env.example`；**严禁写入生产域名/密钥**。
- `VITE_SERVICE_PHONE`：平台客服/业务员联系电话（构建时注入），用于「我的 → 一键联系客服/业务员」的 `uni.makePhoneCall`；留空时页面提示未配置，源码不硬编码任何真实手机号。
- 微信开发者工具本地联调需在「详情 → 本地设置」勾选“不校验合法域名…”；真机需在微信公众平台配置业务域名（HTTPS）。

## 4. 分包与页面清单
主包（`pages`）保留高频 tabBar 与核心下单页：
- `pages/index/index` 首页、`pages/category/index` 分类、`pages/cart/index` 购物车、`pages/order/list` 订单列表（Tab + 下拉刷新 + 上拉分页）、`pages/order/confirm` 确认订单（现结/OWNER 赊销 + 真实运费试算）、`pages/product/detail` 商品详情、`pages/mine/index` 双角色工作台、`pages/login/index` 登录、`pages/legal/index` 隐私与合规。

分包（`subPackages`）：
- `subpkg-store`：`register` 门店入驻与认证（门头照/营业执照真实上传 `scene=STORE_CERT`）、`switch` 切换门店、`members` 门店子账号（仅 OWNER 可增/禁/启 STAFF）。
- `subpkg-biz`：`order-detail` 订单详情（模式 A 待确认赊销单 OWNER 确认卡、STAFF 禁用提示、自助秒退/对公已核销引导售后、确认收货、再来一单）、`payment` 支付收银台（App 微信/支付宝、小程序仅微信 JSAPI + 对公回单、H5 仅对公回单）、`credit` 月结赊销与预存款（仅 OWNER，额度卡实心 `#0A72E0`/冻结逾期 `#E5484D`、账单明细、授信/预存流水、线上/线下还款）、`return-create` / `return-list` / `return-detail` 售后退货与破损仅退款（RETURN_GOODS 仅已出库单；DAMAGE_REFUND 相机现拍强制上传 `scene=RETURN_DAMAGE` 且硬禁 RETURN_GIFT；破门槛赠品二选一；待审核可撤回与赠品欠款提示）、`invoice` / `invoice-create` / `invoice-detail` 开票抬头与申请（企业税号/开户行必填校验、专票完整信息校验、抬头快照与 RED_FLUSHED 红冲徽章）。
- `subpkg-sfa`：`visit` 拜访打卡（门店 ID 手工查询、原生 `gcj02` 定位、相机现拍、multipart 提交、超距异常说明弹窗、MANUAL 降级、APP_ONLY 引导 App、首次坐标提报与历史记录）、`assisted-order` 模式 A 代下单（生成待确认订单与分享卡片/`onShareAppMessage`/复制令牌）、`commission` 推广奖励与提现（负余额红色「待追偿」、直推/间推团队、奖励流水、前端防重 requestNo 的银行卡提现与提现记录）。

## 5. 隐私与合规
- 除纯政策阅读页 `pages/legal/index` 外，所有业务页面均渲染 `PrivacyGate` 隐私政策弹窗：同意前所有业务请求在 `src/utils/request.ts`、`src/utils/upload.ts` 被阻断；定位、相机现拍、微信登录、支付 SDK 调起前均再次校验 `isPrivacyAccepted()`，不初始化任何统计/推送/商业地图 SDK。
- `manifest.json` 关闭 uni 统计（`uniStatistics.enable=false`），未引入任何商业地图 SDK；定位仅使用原生 `uni.getLocation({ type: 'gcj02' })`（SFA 打卡经 `uni.getLocation`/`wx.getLocation` 原生能力，H5 仅允许手动填写 gcj02 坐标并提示前往 App/小程序打卡）。
- 图片上传统一走 `uni.uploadFile` multipart（`satoken` 头 + 隐私前置校验 + json-bigint 解析）：`STORE_CERT`、`PAYMENT_PROOF`、`RETURN_DAMAGE`。
- 金额全链路字符串处理（`src/utils/money.ts` 分位算术，无 `parseFloat`），不使用 `linear-gradient`，所有金额/数量/单号使用 `.num`/`.num-money`。

## 6. 已核查的后端缺口（本任务不伪造数据、不修改后端）
- **业务员名下门店列表接口缺失**：`GET /api/v1/sfa/stores` 不存在；拜访打卡与模式 A 代下单页采用“手工输入归属门店 ID → `GET /api/v1/customer/stores/{storeId}` 校验归属”方式（后端仍强制校验归属业务员）。
- **业务员跨店 SKU 列表/报价接口缺失**：门店商品与报价接口要求当前门店成员上下文，业务员无法为名下非成员门店拉取商品目录/报价；模式 A 代下单页采用“手工填写 SKU ID + 箱数”，价格/赠品/运费均以后端提交时重算结果为准，前端不展示/不提交任何金额。
- **门店端图片/发票 PDF 预览接口缺失**：上传接口返回对象 key，后台预览接口 `/api/v1/admin/files/preview` 仅后台角色可读；门店端上传后展示本地预览，历史记录展示对象 key 标识，不伪造可访问 URL。发票电子文件同理。
- **门店端业务员联系电话接口缺失**：门店档案仅返回 `salesmanId` 无电话；「联系客服/业务员」使用构建期注入的 `VITE_SERVICE_PHONE`，未配置时如实提示。
- **模式 A 待确认订单 shareToken 仅代下单响应返回**：订单详情接口不返回 `shareToken`，店主确认时需由业务员分享确认令牌（分享卡片/链接查询参数携带）后在详情页确认卡输入或自动带入。
- **重新提交门店认证审核接口缺失**：`REJECTED` 状态保存资料不会重置审核状态，页面已如实提示联系平台重新审核。
- **预存款充值/扣款管理接口未面向门店开放**：仅展示预存款余额与流水；门店端还款支持线上（按端隔离）与线下对公回单上传。
