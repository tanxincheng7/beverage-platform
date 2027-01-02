# app-uniapp — 饮料整箱订货客户端（Uni-app Vue 3 + TypeScript + Pinia）

> 任务 3.2a：初始化 `app-uniapp/` 工程骨架与核心订货闭环（登录/隐私、门店切换、首页、分类搜索、商品详情、门店入驻、购物车、确认订单）。

## 1. 技术栈与兼容性
- `@dcloudio/*`：`3.0.0-alpha-5040120261223001`（Vue 3 编译器 5.41，镜像源可用且一致的发布版本）
- Vue `3.4.21`、Pinia `2.1.7`、Vite `5.2.8`、TypeScript `~5.9.3`、vue-tsc `2.2.10`、Sass `1.77.8`
- Node 24 / pnpm 12 实测通过：`pnpm typecheck`、`pnpm build:mp-weixin`、`pnpm build:h5`
- 工程同时兼容 HBuilderX 打开云打包（`manifest.json` 已配置 App 端隐私提示、权限说明、iOS `ITSAppUsesNonExemptEncryption=false`）与微信开发者工具调试：`manifest.json` 的 `mp-weixin.appid` 为占位 `touristappid`（游客模式），云打包/真机预览前请替换为自有真实 AppID；`appid` 为 `__UNI__...` 占位，需在 DCloud 重新获取。

## 2. 常用命令
```bash
pnpm install
pnpm dev:mp-weixin     # 生成 dist/dev/mp-weixin，用微信开发者工具导入
pnpm build:mp-weixin   # 生成 dist/build/mp-weixin
pnpm build:h5          # 生成 dist/build/h5（本地浏览器自查；/api 由 Vite devServer/网关代理）
pnpm typecheck         # vue-tsc --noEmit
```

## 3. 后端地址配置
- 默认 App / 微信小程序直连本地 `http://127.0.0.1:8080`；H5 默认同源 `/api`（Vite devServer 代理至本地 8080）。
- 真机/测试环境通过构建环境变量 `VITE_API_BASE_URL` 覆盖，参考 `.env.example`；**严禁写入生产域名/密钥**。
- 微信开发者工具本地联调需在「详情 → 本地设置」勾选“不校验合法域名…”；真机需在微信公众平台配置业务域名（HTTPS）。

## 4. 隐私与合规
- 除纯政策阅读页 `pages/legal/index`（无任何业务请求、允许未同意前直接阅读政策正文）外，所有业务页面（首页、分类、商品详情、购物车、确认订单、门店入驻、切换门店、订单占位、我的、登录）均渲染 `PrivacyGate` 隐私政策弹窗：同意前所有业务请求在 `src/utils/request.ts` 被阻断，不初始化任何微信/支付宝/推送/统计 SDK；同意后若因隐私版本升级导致的加载失败页面会自动重载。
- `manifest.json` 关闭 uni 统计（`uniStatistics.enable=false`），未引入任何商业地图 SDK；定位仅使用原生 `uni.getLocation({ type: 'gcj02' })`，H5 仅允许手动填写坐标。
- 隐私政策 / 第三方 SDK 清单简版正文见 `src/content/legal.ts` 与 `pages/legal/index`，对齐 `docs/compliance/`。

## 5. 已核查的后端缺口（本任务不伪造数据、不擅自改后端）
- **自助账号注销接口缺失**：`AuthController` 无注销/停用接口；「我的 → 账号注销」已保留入口并如实提示，待 Task 3.2b 补齐最小后端接口。
- **隐私同意记录服务端落库接口缺失**：`docs/compliance/04` 要求同意记录落库（时间 + 版本）；当前仅在本地存储记录已同意版本，未伪造服务端留痕，待 Task 3.2b 增加同意记录接口后接入。
- **门店端通用图片上传接口缺失**：门店入驻页的“选择图片”仅做本地预览，不伪造远程 URL；可填写已有图片 URL/key，或由后台/后续接口上传；重新提交认证审核（REJECTED 重置为 PENDING）接口同样缺失，页面已有如实提示。
- **门店自助赊销下单接口缺失**：`POST /api/v1/store/orders` 仅支持现结（`payChannel` 不含 CREDIT）；结算页赊销对比卡按真实授信账户数据展示资格与额度，但因后端无自助赊销下单接口而如实禁用并标注“暂未开放”（业务员代下单 + 店主确认流程已有接口）。
- **门店端商品分类名称接口缺失**：`GET /api/v1/store/products` 仅返回 `categoryId`；分类页左侧按真实 `categoryId` 分组展示。
- **门店端运费试算/运费模板列表接口缺失**：报价接口不含运费，结算页运费展示 ¥0.00 并注明提交时由后端按配送方式与运费模板复核（当前不传 `freightTemplateId`，后端按 0.00 计算）。
- **门店端买赠规则列表 / 实时库存接口缺失**：满赠条与角标仅在报价接口返回赠品快照时展示；区域卡展示“可售/本区域限售”，不伪造库存文案。
- **商品详情 4 级价格数据不完整**：`StoreSkuDetailVo` 仅返回 `storeSpecificPrice`、`ladderPrices`、`basePrice`，不返回 `TIER_REGION` 各级价格；详情页价格横条展示当前命中级别（含报价命中的等级/区域价）+ 专属价 + 阶梯价 + 基础价，未命中等级价时无法列出各等级价。
- **商品详图与定位缺口**：`StoreSkuDetailVo` 仅返回单个 `mainImage`（详情图集仅展示该图/占位）；无门店端实时库存接口；H5 浏览器定位为 WGS84，为避免坐标体系不一致仅支持手动填写 gcj02。
- **微信登录接口缺失**：登录页仅在 `#ifdef MP-WEIXIN` 下预留按钮提示，不调用 `wx.login`。
