# DESIGN-SYSTEM.md — 饮料整箱订货平台设计规范（admin-web + app-uniapp）

> 冻结版本：v1.0（Sprint 3 前端开工前拍板）。本文件是**代码级 Token 唯一来源**，`admin-web/src/styles/tokens.css` 与 `app-uniapp/src/uni.scss` 必须与本文件逐值一致；改值先改本文件。
> 关联：`docs/01-BUSINESS-RULES.md`（业务语义）、`docs/03-ENUMS-AND-ERRORS.md`（状态枚举）。

---

## 0. 设计定位与三条硬约束

| 维度 | 决策 |
|---|---|
| 气质 | 清爽 · 冰感 · 高信任度快消大厂风。**禁用**紫蓝渐变、霓虹发光、实心大色块后台模板感 |
| 主色 | 冰海蓝 `#0A72E0`（H≈210°，略偏青，户外强光下仍可辨） |
| 强调 | 暖琥珀 `#F5A524`（待处理/待办）＋ 促销橙 `#FF7A1A`（满赠/热销），**仅用于徽章与标签**，不铺底 |
| 中性 | 冷调灰白。页面底 `#F4F7FA`，卡片 `#FFFFFF`，**不做暗色模式**（户外强光场景优先，且三端一致性成本高） |
| 金额/箱数 | 一律 `font-variant-numeric: tabular-nums lining-nums` + 数字字体栈，**任何列表/卡片/表单中数字必须等宽右对齐** |
| 涨跌配色 | 财务/账本方向沿用中国习惯：**增加=红 `#E5484D`，减少=绿 `#12A150`**（授信流水、佣金流水、账单对比） |
| 点击热区 | App 端所有可点元素 **≥ 88rpx × 88rpx**（视觉可小于热区，用 padding 外扩）；PC 端 ≥ 32px |

### 禁止清单（Code Review 直接打回）
1. `linear-gradient` 做按钮/卡片底（仅允许 `--shadow-brand` 投影模拟立体感）；
2. 用 `red`/`green`/`orange` 原色；一律走语义 Token；
3. 金额用 `float`/非等宽字体/左对齐；
4. 状态用「实心彩色大色块 + 白字」铺满整行；实心只允许 4 个高优先级徽章（逾期锁定/人工冻结/满赠/报损）；
5. 阴影用纯黑 `rgba(0,0,0,.2)`；统一用冷调 `rgba(14,20,28,·)`。

---

## 1. 全局 Token 表

### 1.1 色板

| Token | 值 | 用途 |
|---|---|---|
| `--brand-50` | `#F1F8FF` | 主色浅底 / 表格 hover / 选中态底 |
| `--brand-100` | `#E1EEFE` | 徽章底 / 选中项底 |
| `--brand-200` | `#C2DDFD` | 弱描边 |
| `--brand-300` | `#92C4FB` | 禁用态描边 |
| `--brand-400` | `#56A4F7` | 图标次级 |
| `--brand-500` | `#2086F0` | 主色 hover |
| **`--brand-600`** | **`#0A72E0`** | **主色（按钮/链接/选中/进度）** |
| `--brand-700` | `#095BB6` | 主色按下 / 文字链接 hover |
| `--brand-800` | `#0B4A8F` | 深色文字（浅底上） |
| `--brand-900` | `#0C3B70` | 极深（侧边栏选中文字备用） |
| `--ice-50` | `#F4FAFF` | 冰感页面底（App 首页顶区） |
| `--cyan-50` | `#E7F6FA` | 履约中徽章底 |
| `--cyan-100` | `#D3EEF4` | — |
| `--cyan-500` | `#12B5CB` | 履约中（待配货/配货中） |
| `--cyan-700` | `#0A6E80` | 履约中徽章字 |
| `--amber-50` | `#FFF8EB` | 待办浅底 / 未认证条底 |
| `--amber-100` | `#FFEBC8` | 待办徽章底 |
| `--amber-200` | `#FFD9A0` | 待办描边 |
| `--amber-500` | `#F5A524` | **待处理/待办**、人工冻结实心 |
| `--amber-700` | `#A85A00` | 待办徽章字 |
| `--promo-50` | `#FFF2E8` | 满赠浅底 |
| `--promo-500` | `#FF7A1A` | **满赠/热销/限时**（仅徽章实心） |
| `--promo-600` | `#E0630A` | 促销橙按下 |
| `--success-50` | `#E9F8EF` | 成功底 |
| `--success-200` | `#A9E3C2` | 成功描边 |
| `--success-500` | `#12A150` | 成功 / 已完成 / 金额减少 |
| `--success-700` | `#0B7A3B` | 成功徽章字 |
| `--warning-50` | `#FFF4E0` | 警告底 |
| `--warning-500` | `#F5A524` | 警告（同 amber-500） |
| `--danger-50` | `#FDECEC` | 危险底 |
| `--danger-200` | `#F7B9BB` | 危险描边 |
| `--danger-500` | `#E5484D` | 危险 / 逾期锁定实心 / 金额增加 |
| `--danger-700` | `#B4232A` | 危险徽章字 |
| `--info-50` | `#E8F1FE` | 信息底 |
| `--info-500` | `#0A72E0` | 信息（同 brand-600） |

### 1.2 中性灰（冷调）

| Token | 值 | 用途 |
|---|---|---|
| `--gray-0` | `#FFFFFF` | 卡片/表层 |
| `--gray-25` | `#FAFCFE` | 表格斑马（备用） |
| `--gray-50` | `#F4F7FA` | **页面底** / 表头底 |
| `--gray-100` | `#EAEFF5` | 下沉区 / 分割块 |
| `--gray-200` | `#DCE3EC` | 边框-强（输入框 hover） |
| `--gray-300` | `#C6D0DC` | 边框-更强（禁用） |
| `--gray-400` | `#9AA7B6` | 占位符 / 禁用文字 |
| `--gray-500` | `#6B7887` | 文字-四级（辅助说明） |
| `--gray-600` | `#4A5665` | 文字-三级 |
| `--gray-700` | `#333E4C` | 文字-二级 |
| `--gray-800` | `#16202C` | **文字-一级（主文字）** |
| `--gray-900` | `#0E141C` | 标题 / 金额主数字 |

**文字 4 级**：`--text-1: #16202C`（主）｜`--text-2: #333E4C`（正文）｜`--text-3: #4A5665`（次要）｜`--text-4: #6B7887`（辅助）｜`--text-disabled: #9AA7B6`
**边框 2 级**：`--border-subtle: #E6ECF2`（分割线/卡片描边）｜`--border-strong: #CBD5E0`（输入框/按钮描边）
**背景 2 级**：`--bg-page: #F4F7FA`｜`--bg-surface: #FFFFFF`（另 `--bg-sunken: #EDF1F6` 用于页内分组）

### 1.3 圆角 / 投影 / 动效

| Token | 值 | 用途 |
|---|---|---|
| `--r-xs` | `4px` / `8rpx` | 徽章、Tag |
| `--r-sm` | `6px` / `12rpx` | 输入框、按钮（小） |
| `--r-md` | `8px` / `16rpx` | **默认**：按钮、输入、表格容器 |
| `--r-lg` | `12px` / `24rpx` | 卡片、弹窗内块 |
| `--r-xl` | `16px` / `32rpx` | App 卡片、底部弹层顶部 |
| `--r-full` | `999px` | 胶囊、搜索框、头像 |
| `--shadow-xs` | `0 1px 2px rgba(14,20,28,.04)` | 表格行 hover |
| `--shadow-sm` | `0 1px 3px rgba(14,20,28,.06), 0 1px 2px rgba(14,20,28,.04)` | 卡片 |
| `--shadow-md` | `0 4px 12px rgba(14,20,28,.08)` | 下拉、浮层 |
| `--shadow-lg` | `0 12px 32px rgba(14,20,28,.12)` | 抽屉、弹窗 |
| `--shadow-brand` | `0 6px 16px rgba(10,114,224,.28)` | 主按钮 / 打卡大按钮 |
| `--ease-out` | `cubic-bezier(.16,1,.3,1)` | 弹层进入 200ms |
| `--ease-in-out` | `cubic-bezier(.4,0,.2,1)` | 状态切换 150ms |

### 1.4 字号 / 字重 / 数字

**字体栈**
```css
--font-sans: -apple-system, BlinkMacSystemFont, "HarmonyOS Sans SC", "PingFang SC",
             "Hiragino Sans GB", "Microsoft YaHei", "Noto Sans SC", system-ui, sans-serif;
/* 金额/箱数/单号专用：优先 DIN 系等宽数字，缺失时回退到系统等宽 */
--font-num: "DIN Alternate", "Bahnschrift", "Roboto Mono", ui-monospace, "SF Mono",
            "Helvetica Neue", var(--font-sans);
```

**PC（px）**：11（仅徽章）｜12（表头/辅助）｜13（表格密排）｜**14（正文默认）**｜16（小标题）｜18（卡片标题）｜20（弹窗标题）｜24（页面标题）｜28（KPI 数字）｜32（详情大数字）
**App（rpx）**：20（徽章）｜22（辅助）｜24（次要）｜**28（正文默认）**｜30（列表主文字）｜32（小标题）｜36（**箱数**）｜40（卡片标题）｜44（**金额主数字**）｜52（KPI/额度大数字）
**字重**：400 正文｜500 强调｜600 标题/金额/箱数｜700 仅 App 大额数字与异常告警

**数字铁律（全局强制类）**
```css
.num {
  font-family: var(--font-num);
  font-variant-numeric: tabular-nums lining-nums;
  font-feature-settings: "tnum" 1, "lnum" 1;
  letter-spacing: .01em;
}
.num--money { text-align: right; }            /* 金额列一律右对齐 */
.num--qty   { text-align: right; min-width: 2em; }  /* 箱数列右对齐 */
```

### 1.5 业务状态徽章（全套，浅底+深字+1px 同色描边）

| 徽章 | 枚举 | 底 | 字 | 描边 | 圆点 |
|---|---|---|---|---|---|
| 待付款 | `WAIT_PAY` | `#FFF4E0` | `#A85A00` | `#FFD9A0` | `#F5A524` |
| 待确认 | `WAIT_OWNER_CONFIRM` | `#FFF4E0` | `#A85A00` | `#FFD9A0` | `#F5A524` |
| 待配货 | `PAID_WAIT_PICK` | `#E7F6FA` | `#0A6E80` | `#A9E1EC` | `#12B5CB` |
| 配货中 | `PICKING` | `#E7F6FA` | `#0A6E80` | `#A9E1EC` | `#12B5CB` |
| 已发货 | `SHIPPED` | `#E8F1FE` | `#095BB6` | `#BFDBFB` | `#0A72E0` |
| 已完成 | `RECEIVED` / `COMPLETED` | `#E9F8EF` | `#0B7A3B` | `#A9E3C2` | `#12A150` |
| 已取消 | `CANCELLED` / `REFUNDED` | `#F1F4F8` | `#5A6675` | `#DCE3EC` | `#9AA7B6` |
| 退款中 | `REFUNDING` | `#FFF4E0` | `#A85A00` | `#FFD9A0` | `#F5A524` |
| **逾期锁定** | `OVERDUE_LOCKED` | `#E5484D` 实心 | `#FFFFFF` | `#E5484D` | — |
| **人工冻结** | `FROZEN` | `#F5A524` 实心 | `#FFFFFF` | `#F5A524` | — |
| **满赠** | `GIFT` / 满赠标签 | `#FF7A1A` 实心 | `#FFFFFF` | `#FF7A1A` | — |
| **报损** | `SCRAP_STOCK` / `DAMAGE_REFUND` | `#FDECEC` | `#B4232A` | `#F7B9BB` | `#E5484D` |

徽章尺寸：PC `height 22px / padding 0 8px / font 12px / radius 4px`；App `height 36rpx / padding 0 12rpx / font 20rpx / radius 8rpx`。圆点 `6px`（App `12rpx`），与文字间距 `4px`。

---

## 2. `admin-web` — `src/styles/tokens.css`

```css
/* tokens.css — 与 docs/DESIGN-SYSTEM.md v1.0 逐值一致，禁止在此文件外定义颜色字面量 */
:root {
  /* ---- brand ---- */
  --brand-50:#F1F8FF; --brand-100:#E1EEFE; --brand-200:#C2DDFD; --brand-300:#92C4FB;
  --brand-400:#56A4F7; --brand-500:#2086F0; --brand-600:#0A72E0; --brand-700:#095BB6;
  --brand-800:#0B4A8F; --brand-900:#0C3B70;
  --ice-50:#F4FAFF;
  /* ---- accent ---- */
  --cyan-50:#E7F6FA; --cyan-100:#D3EEF4; --cyan-500:#12B5CB; --cyan-700:#0A6E80;
  --amber-50:#FFF8EB; --amber-100:#FFEBC8; --amber-200:#FFD9A0; --amber-500:#F5A524; --amber-700:#A85A00;
  --promo-50:#FFF2E8; --promo-500:#FF7A1A; --promo-600:#E0630A;
  /* ---- semantic ---- */
  --success-50:#E9F8EF; --success-200:#A9E3C2; --success-500:#12A150; --success-700:#0B7A3B;
  --warning-50:#FFF4E0; --warning-500:#F5A524;
  --danger-50:#FDECEC;  --danger-200:#F7B9BB;  --danger-500:#E5484D;  --danger-700:#B4232A;
  --info-50:#E8F1FE;    --info-500:#0A72E0;
  /* ---- neutral ---- */
  --gray-0:#FFFFFF; --gray-25:#FAFCFE; --gray-50:#F4F7FA; --gray-100:#EAEFF5;
  --gray-200:#DCE3EC; --gray-300:#C6D0DC; --gray-400:#9AA7B6; --gray-500:#6B7887;
  --gray-600:#4A5665; --gray-700:#333E4C; --gray-800:#16202C; --gray-900:#0E141C;
  --text-1:#16202C; --text-2:#333E4C; --text-3:#4A5665; --text-4:#6B7887; --text-disabled:#9AA7B6;
  --border-subtle:#E6ECF2; --border-strong:#CBD5E0;
  --bg-page:#F4F7FA; --bg-surface:#FFFFFF; --bg-sunken:#EDF1F6;
  /* ---- radius / shadow / motion ---- */
  --r-xs:4px; --r-sm:6px; --r-md:8px; --r-lg:12px; --r-xl:16px; --r-full:999px;
  --shadow-xs:0 1px 2px rgba(14,20,28,.04);
  --shadow-sm:0 1px 3px rgba(14,20,28,.06),0 1px 2px rgba(14,20,28,.04);
  --shadow-md:0 4px 12px rgba(14,20,28,.08);
  --shadow-lg:0 12px 32px rgba(14,20,28,.12);
  --shadow-brand:0 6px 16px rgba(10,114,224,.28);
  --ease-out:cubic-bezier(.16,1,.3,1); --ease-in-out:cubic-bezier(.4,0,.2,1);
  /* ---- type ---- */
  --font-sans:-apple-system,BlinkMacSystemFont,"HarmonyOS Sans SC","PingFang SC","Hiragino Sans GB",
              "Microsoft YaHei","Noto Sans SC",system-ui,sans-serif;
  --font-num:"DIN Alternate","Bahnschrift","Roboto Mono",ui-monospace,"SF Mono","Helvetica Neue",var(--font-sans);
  --fs-11:11px; --fs-12:12px; --fs-13:13px; --fs-14:14px; --fs-16:16px;
  --fs-18:18px; --fs-20:20px; --fs-24:24px; --fs-28:28px; --fs-32:32px;
  /* ---- layout ---- */
  --sidebar-w:216px; --sidebar-w-collapsed:64px; --topbar-h:56px; --content-pad:20px;
  --table-head-h:40px; --table-row-h:44px; --drawer-w-sm:480px; --drawer-w-md:640px; --drawer-w-lg:880px;

  /* ================= Element Plus 覆盖 ================= */
  --el-color-primary:#0A72E0;
  --el-color-primary-light-3:#56A4F7; --el-color-primary-light-5:#92C4FB;
  --el-color-primary-light-7:#C2DDFD; --el-color-primary-light-8:#E1EEFE;
  --el-color-primary-light-9:#F1F8FF; --el-color-primary-dark-2:#095BB6;
  --el-color-success:#12A150; --el-color-warning:#F5A524; --el-color-danger:#E5484D; --el-color-error:#E5484D;
  --el-color-info:#6B7887;
  --el-text-color-primary:#16202C; --el-text-color-regular:#333E4C;
  --el-text-color-secondary:#4A5665; --el-text-color-placeholder:#9AA7B6;
  --el-border-color:#E6ECF2; --el-border-color-light:#EDF1F6; --el-border-color-lighter:#F1F4F8;
  --el-border-color-extra-light:#F4F7FA; --el-border-color-strong:#CBD5E0;
  --el-fill-color:#F4F7FA; --el-fill-color-light:#FAFCFE; --el-fill-color-lighter:#FFFFFF;
  --el-bg-color:#FFFFFF; --el-bg-color-page:#F4F7FA; --el-bg-color-overlay:#FFFFFF;
  --el-border-radius-base:8px; --el-border-radius-small:6px; --el-border-radius-round:999px;
  --el-font-size-base:14px; --el-font-size-small:12px; --el-font-size-extra-small:11px;
  --el-font-family:var(--font-sans);
  --el-box-shadow-light:0 1px 3px rgba(14,20,28,.06),0 1px 2px rgba(14,20,28,.04);
  --el-box-shadow:0 4px 12px rgba(14,20,28,.08);
  --el-table-header-bg-color:#F4F7FA; --el-table-header-text-color:#4A5665;
  --el-table-row-hover-bg-color:#F1F8FF; --el-table-border-color:#EDF1F6;
  --el-table-text-color:#333E4C; --el-table-tr-bg-color:#FFFFFF;
}

html,body{font-family:var(--font-sans);font-size:14px;color:var(--text-1);background:var(--bg-page);
  -webkit-font-smoothing:antialiased;text-rendering:optimizeLegibility;}

.num{font-family:var(--font-num);font-variant-numeric:tabular-nums lining-nums;
  font-feature-settings:"tnum" 1,"lnum" 1;letter-spacing:.01em;}
.num--money,.num--qty{text-align:right;}
.num--up{color:var(--danger-500);}    /* 金额增加（红） */
.num--down{color:var(--success-500);} /* 金额减少（绿） */

/* 统一徽章（Element Plus el-tag 之外的业务徽章） */
.badge{display:inline-flex;align-items:center;gap:4px;height:22px;padding:0 8px;
  border-radius:var(--r-xs);border:1px solid transparent;font-size:12px;font-weight:500;line-height:1;white-space:nowrap;}
.badge::before{content:"";width:6px;height:6px;border-radius:50%;background:currentColor;opacity:.9;}
.badge--solid::before{display:none;}
.badge--wait{background:#FFF4E0;color:#A85A00;border-color:#FFD9A0;}
.badge--fulfill{background:#E7F6FA;color:#0A6E80;border-color:#A9E1EC;}
.badge--ship{background:#E8F1FE;color:#095BB6;border-color:#BFDBFB;}
.badge--done{background:#E9F8EF;color:#0B7A3B;border-color:#A9E3C2;}
.badge--void{background:#F1F4F8;color:#5A6675;border-color:#DCE3EC;}
.badge--scrap{background:#FDECEC;color:#B4232A;border-color:#F7B9BB;}
.badge--overdue{background:#E5484D;color:#FFF;border-color:#E5484D;}
.badge--frozen{background:#F5A524;color:#FFF;border-color:#F5A524;}
.badge--gift{background:#FF7A1A;color:#FFF;border-color:#FF7A1A;}
```

### 2.1 Element Plus 组件覆盖要点（`element-overrides.scss`）

```scss
/* ---------- 布局骨架 ---------- */
.app-sidebar{width:var(--sidebar-w);background:var(--bg-surface);border-right:1px solid var(--border-subtle);}
.app-sidebar.is-collapsed{width:var(--sidebar-w-collapsed);}
.app-sidebar .el-menu{border-right:0;--el-menu-item-height:44px;--el-menu-bg-color:transparent;
  --el-menu-text-color:var(--text-3);--el-menu-hover-bg-color:var(--gray-50);
  --el-menu-active-color:var(--brand-600);--el-menu-item-font-size:14px;}
.app-sidebar .el-menu-item,.app-sidebar .el-sub-menu__title{margin:2px 8px;border-radius:var(--r-md);}
.app-sidebar .el-menu-item.is-active{background:var(--brand-50);color:var(--brand-600);font-weight:600;
  box-shadow:inset 3px 0 0 var(--brand-600);}     /* 选中态：左 3px 品牌条 + 浅蓝底 + 600 字重 */
.app-sidebar .el-sub-menu.is-active>.el-sub-menu__title{color:var(--brand-600);}
.app-sidebar .el-menu-item .el-icon{font-size:18px;margin-right:10px;}

.app-topbar{height:var(--topbar-h);background:var(--bg-surface);border-bottom:1px solid var(--border-subtle);
  padding:0 var(--content-pad);display:flex;align-items:center;gap:16px;}
.app-topbar .breadcrumb{font-size:13px;color:var(--text-4);}
.app-topbar .breadcrumb .is-link{color:var(--text-3);font-weight:400;}
.app-topbar .breadcrumb .current{color:var(--text-1);font-weight:500;}
.app-content{padding:var(--content-pad);background:var(--bg-page);}

/* ---------- 按钮 ---------- */
.el-button{font-weight:500;border-radius:var(--r-md);}
.el-button--primary{box-shadow:var(--shadow-brand);}          /* 主按钮带品牌投影，全页仅 1 个 */
.el-button--primary.is-plain{box-shadow:none;background:var(--brand-50);border-color:var(--brand-200);color:var(--brand-700);}
.el-button.is-text{color:var(--brand-600);}                   /* 表格操作列用 text 按钮，避免按钮堆叠 */

/* ---------- KPI 统计卡片 ---------- */
.kpi-card{background:var(--bg-surface);border:1px solid var(--border-subtle);border-radius:var(--r-lg);
  box-shadow:var(--shadow-sm);padding:16px 20px;min-height:88px;display:flex;flex-direction:column;justify-content:space-between;}
.kpi-card__label{font-size:12px;color:var(--text-4);display:flex;align-items:center;gap:6px;}
.kpi-card__value{font-family:var(--font-num);font-variant-numeric:tabular-nums lining-nums;
  font-size:28px;font-weight:600;color:var(--gray-900);line-height:1.15;}
.kpi-card__unit{font-size:13px;font-weight:400;color:var(--text-4);margin-left:4px;}
.kpi-card__trend{font-size:12px;display:inline-flex;align-items:center;gap:2px;}
.kpi-card__trend.is-up{color:var(--danger-500);} .kpi-card__trend.is-down{color:var(--success-500);}
.kpi-card--alert{border-color:var(--danger-200);background:var(--danger-50);}

/* ---------- 紧凑数据表格 ---------- */
.el-table{--el-table-header-bg-color:var(--gray-50);--el-table-row-hover-bg-color:var(--brand-50);
  border:1px solid var(--border-subtle);border-radius:var(--r-lg);overflow:hidden;font-size:13px;}
.el-table th.el-table__cell{height:var(--table-head-h);padding:0;font-size:12px;font-weight:600;
  color:var(--text-3);background:var(--gray-50);border-bottom:1px solid var(--border-subtle);}
.el-table td.el-table__cell{height:var(--table-row-h);padding:0;color:var(--text-2);}
.el-table .cell{padding:0 12px;line-height:1.4;}
.el-table--striped .el-table__row--striped td.el-table__cell{background:var(--gray-25);} /* 斑马纹极淡，可关 */
.el-table__fixed-right{box-shadow:-4px 0 12px rgba(14,20,28,.04);}   /* 操作列固定右侧 */
.el-table .col-money .cell,.el-table .col-qty .cell{text-align:right;
  font-family:var(--font-num);font-variant-numeric:tabular-nums lining-nums;}
.el-table .col-money .cell{color:var(--gray-900);font-weight:600;}
.el-table .col-status .cell{white-space:nowrap;}
.el-table .col-op .cell{display:flex;gap:4px;justify-content:flex-end;}
.el-table .el-button.is-text{padding:0 6px;height:28px;font-size:13px;}
/* 表格容器：搜索区 / 工具条 / 分页 三段式 */
.table-page{display:flex;flex-direction:column;gap:12px;}
.table-page__toolbar{display:flex;align-items:center;justify-content:space-between;gap:12px;}
.table-page__pager{display:flex;justify-content:flex-end;padding-top:4px;}

/* ---------- 筛选项排布 ---------- */
.filter-bar{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px 16px;align-items:end;}
.filter-bar .filter-item{display:flex;align-items:center;gap:8px;}
.filter-bar .filter-item__label{flex:0 0 72px;text-align:right;font-size:13px;color:var(--text-3);}
.filter-bar .filter-item .el-select,.filter-bar .filter-item .el-input{flex:1;min-width:0;}
.filter-bar__more{grid-column:1/-1;}                     /* 高级筛选折叠区 */
@media (max-width:1440px){.filter-bar{grid-template-columns:repeat(3,minmax(0,1fr));}}
@media (max-width:1180px){.filter-bar{grid-template-columns:repeat(2,minmax(0,1fr));}}

/* ---------- 详情抽屉 ---------- */
.el-drawer{border-radius:var(--r-xl) 0 0 var(--r-xl);}      /* 右侧抽屉，左上角圆角 */
.el-drawer__header{margin:0;height:56px;padding:0 24px;display:flex;align-items:center;
  border-bottom:1px solid var(--border-subtle);font-size:18px;font-weight:600;color:var(--text-1);}
.el-drawer__header .el-drawer__title{font-size:18px;font-weight:600;color:var(--text-1);}
.el-drawer__body{padding:24px;background:var(--bg-page);}   /* 抽屉内用页面底，卡片浮起，层次清晰 */
.el-drawer__footer{padding:12px 24px;border-top:1px solid var(--border-subtle);background:var(--bg-surface);
  display:flex;justify-content:flex-end;gap:8px;}
.drawer-section{background:var(--bg-surface);border:1px solid var(--border-subtle);border-radius:var(--r-lg);
  padding:16px 20px;margin-bottom:16px;}
.drawer-section__title{font-size:14px;font-weight:600;color:var(--text-1);margin:0 0 12px;
  display:flex;align-items:center;gap:8px;}
.drawer-section__title::before{content:"";width:3px;height:14px;border-radius:2px;background:var(--brand-600);}
.drawer-desc{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px 24px;}
.drawer-desc dt{font-size:12px;color:var(--text-4);margin:0 0 2px;}
.drawer-desc dd{margin:0;font-size:14px;color:var(--text-1);}
.drawer-desc dd.num{font-family:var(--font-num);font-variant-numeric:tabular-nums lining-nums;font-weight:600;}
/* 抽屉宽度三档：480 单据详情 / 640 审核表单 / 880 复杂聚合（账单+流水+订单） */
.el-drawer.drawer--sm{--el-drawer-size:480px;} .el-drawer.drawer--md{--el-drawer-size:640px;}
.el-drawer.drawer--lg{--el-drawer-size:880px;}
```

### 2.2 PC 端排布准则（硬性）

| 场景 | 准则 |
|---|---|
| 页面骨架 | 左导航 216px + 顶栏 56px + 内容区 `padding 20px`；内容区最大宽不限（数据表优先占满） |
| 页面标题 | 24px/600 + 副标题 13px/tertiary，同一行右侧放「主操作按钮」（全页唯一 primary） |
| KPI 区 | 一行 4 张（`grid-template-columns:repeat(4,1fr);gap:16px`）；超过 4 个指标改为 2 行或下钻 |
| 筛选区 | 一行最多 4 项，`label 72px 右对齐 + 8px + 控件`；查询/重置按钮置于筛选区末行右侧 |
| 表格 | 列数 > 8 时开启横向滚动 + 固定「单号列」与「操作列」；行高 44px 不压缩；金额/箱数列右对齐等宽 |
| 操作列 | 最多 3 个 text 按钮（`详情 / 审核 / 更多▾`），第 4 个起收进 `更多` 下拉；危险操作二次确认 |
| 状态列 | 只放徽章，不放文字说明；需说明时用 `el-tooltip` |
| 详情抽屉 | 头（标题+状态徽章）/ 体（分组卡片，2 列描述列表）/ 脚（固定操作条）；宽度按复杂度选 480/640/880 |
| 空态 | 表格空态居中插画 + 一句可执行引导（如「暂无待配货订单，去订单列表看看」） |
| 加载 | 表格用 `v-loading`；抽屉用骨架屏；**禁止**整页遮罩 |

---

## 3. `app-uniapp` — `src/uni.scss`

> `uni.scss` 由 uni-app 自动注入每个组件，**只放 SCSS 变量**（编译期）；CSS 自定义属性放 `App.vue` 的 `<style>`（运行期，供主题/暗色扩展）。
> `1px` 边框统一用 `rpx` 表达：`1px ≈ 2rpx`（750 设计稿基准）。

```scss
/* uni.scss — 与 docs/DESIGN-SYSTEM.md v1.0 逐值一致 */
/* ---------- brand ---------- */
$brand-50:#F1F8FF; $brand-100:#E1EEFE; $brand-200:#C2DDFD; $brand-300:#92C4FB;
$brand-400:#56A4F7; $brand-500:#2086F0; $brand-600:#0A72E0; $brand-700:#095BB6;
$brand-800:#0B4A8F; $brand-900:#0C3B70; $ice-50:#F4FAFF;
/* ---------- accent ---------- */
$cyan-50:#E7F6FA; $cyan-500:#12B5CB; $cyan-700:#0A6E80;
$amber-50:#FFF8EB; $amber-100:#FFEBC8; $amber-200:#FFD9A0; $amber-500:#F5A524; $amber-700:#A85A00;
$promo-50:#FFF2E8; $promo-500:#FF7A1A; $promo-600:#E0630A;
/* ---------- semantic ---------- */
$success-50:#E9F8EF; $success-200:#A9E3C2; $success-500:#12A150; $success-700:#0B7A3B;
$warning-50:#FFF4E0; $warning-500:#F5A524;
$danger-50:#FDECEC;  $danger-200:#F7B9BB;  $danger-500:#E5484D;  $danger-700:#B4232A;
$info-50:#E8F1FE;    $info-500:#0A72E0;
/* ---------- neutral ---------- */
$gray-0:#FFFFFF; $gray-25:#FAFCFE; $gray-50:#F4F7FA; $gray-100:#EAEFF5;
$gray-200:#DCE3EC; $gray-300:#C6D0DC; $gray-400:#9AA7B6; $gray-500:#6B7887;
$gray-600:#4A5665; $gray-700:#333E4C; $gray-800:#16202C; $gray-900:#0E141C;
$text-1:#16202C; $text-2:#333E4C; $text-3:#4A5665; $text-4:#6B7887; $text-disabled:#9AA7B6;
$border-subtle:#E6ECF2; $border-strong:#CBD5E0;
$bg-page:#F4F7FA; $bg-surface:#FFFFFF; $bg-sunken:#EDF1F6;
/* ---------- radius ---------- */
$r-xs:8rpx; $r-sm:12rpx; $r-md:16rpx; $r-lg:24rpx; $r-xl:32rpx; $r-full:999rpx;
/* ---------- shadow ---------- */
$shadow-sm:0 2rpx 6rpx rgba(14,20,28,.06),0 1rpx 2rpx rgba(14,20,28,.04);
$shadow-md:0 8rpx 24rpx rgba(14,20,28,.08);
$shadow-lg:0 24rpx 64rpx rgba(14,20,28,.12);
$shadow-brand:0 12rpx 32rpx rgba(10,114,224,.28);
/* ---------- type ---------- */
$fs-badge:20rpx; $fs-aux:22rpx; $fs-sm:24rpx; $fs-base:28rpx; $fs-list:30rpx;
$fs-title:32rpx; $fs-qty:36rpx; $fs-card-title:40rpx; $fs-money:44rpx; $fs-kpi:52rpx;
$fw-regular:400; $fw-medium:500; $fw-semibold:600; $fw-bold:700;
$font-num:"DIN Alternate","Bahnschrift","Roboto Mono",ui-monospace,"SF Mono","Helvetica Neue",sans-serif;
/* ---------- 间距 ---------- */
$sp-1:8rpx; $sp-2:16rpx; $sp-3:24rpx; $sp-4:32rpx; $sp-5:40rpx; $sp-6:48rpx;
$page-pad:24rpx;                  /* 页面左右安全边距 */
$card-pad:24rpx; $card-gap:16rpx;
$hit-min:88rpx;                   /* 最小点击热区 */
/* ---------- 布局常量 ---------- */
$nav-h:88rpx;                     /* 自定义导航栏高（不含状态栏） */
$tabbar-h:100rpx;                 /* 底部 tabBar 高（不含安全区） */
$bottom-bar-h:120rpx;             /* 底部固定操作栏高（不含安全区） */
$search-h:72rpx;
$stepper-btn:88rpx;               /* 步进器热区 */
$stepper-btn-visual:56rpx;        /* 步进器视觉圆 */
$stepper-num-w:96rpx;
$goods-col-w:343rpx;              /* 双列商品卡宽 = (750 - 24*2 - 16)/2 */
$goods-row-w:702rpx;              /* 单列商品卡宽 = 750 - 24*2 */
$safe-bottom:env(safe-area-inset-bottom);
$safe-bottom-max:env(safe-area-inset-bottom, 0px);

/* ---------- 徽章 mixin ---------- */
@mixin badge($bg,$fg,$bd,$solid:false){
  display:inline-flex;align-items:center;gap:8rpx;height:36rpx;padding:0 12rpx;
  border-radius:$r-xs;border:2rpx solid $bd;background:$bg;color:$fg;
  font-size:$fs-badge;font-weight:$fw-medium;line-height:1;white-space:nowrap;
  @if $solid { font-weight:$fw-semibold; }
}
.badge-wait{@include badge(#FFF4E0,#A85A00,#FFD9A0);}
.badge-fulfill{@include badge(#E7F6FA,#0A6E80,#A9E1EC);}
.badge-ship{@include badge(#E8F1FE,#095BB6,#BFDBFB);}
.badge-done{@include badge(#E9F8EF,#0B7A3B,#A9E3C2);}
.badge-void{@include badge(#F1F4F8,#5A6675,#DCE3EC);}
.badge-scrap{@include badge(#FDECEC,#B4232A,#F7B9BB);}
.badge-overdue{@include badge(#E5484D,#FFFFFF,#E5484D,$solid:true);}
.badge-frozen{@include badge(#F5A524,#FFFFFF,#F5A524,$solid:true);}
.badge-gift{@include badge(#FF7A1A,#FFFFFF,#FF7A1A,$solid:true);}

/* ---------- 数字铁律 ---------- */
.num{font-family:$font-num;font-variant-numeric:tabular-nums lining-nums;
  font-feature-settings:"tnum" 1,"lnum" 1;letter-spacing:.02em;}
.num-money{font-family:$font-num;font-variant-numeric:tabular-nums lining-nums;
  font-weight:$fw-semibold;color:$gray-900;}

/* ---------- 卡片 / 列表 / 按钮 / 步进器 基础类 ---------- */
.card{background:$bg-surface;border-radius:$r-lg;box-shadow:$shadow-sm;padding:$card-pad;}
.card--flat{box-shadow:none;border:2rpx solid $border-subtle;}
.list-row{display:flex;align-items:center;min-height:$hit-min;padding:$sp-3 0;
  border-bottom:2rpx solid $border-subtle;&:last-child{border-bottom:0;}}
.btn-primary{display:flex;align-items:center;justify-content:center;height:$hit-min;
  border-radius:$r-md;background:$brand-600;color:#FFFFFF;font-size:$fs-list;font-weight:$fw-semibold;
  box-shadow:$shadow-brand;&:active{background:$brand-700;transform:scale(.98);}}
.btn-primary.is-disabled{background:$gray-300;color:#FFFFFF;box-shadow:none;}
.btn-ghost{display:flex;align-items:center;justify-content:center;height:$hit-min;
  border-radius:$r-md;background:$brand-50;color:$brand-700;font-size:$fs-base;font-weight:$fw-medium;
  border:2rpx solid $brand-200;}
.stepper{display:flex;align-items:center;}
.stepper__btn{width:$stepper-btn;height:$stepper-btn;display:flex;align-items:center;justify-content:center;}
.stepper__btn-ico{width:$stepper-btn-visual;height:$stepper-btn-visual;border-radius:$r-full;
  display:flex;align-items:center;justify-content:center;font-size:36rpx;font-weight:$fw-semibold;
  background:$brand-50;color:$brand-600;border:2rpx solid $brand-200;}
.stepper__btn--minus .stepper__btn-ico{background:$gray-100;color:$text-3;border-color:$gray-200;}
.stepper__btn.is-disabled .stepper__btn-ico{background:$gray-100;color:$gray-400;border-color:$gray-200;}
.stepper__num{width:$stepper-num-w;height:$stepper-btn-visual;line-height:$stepper-btn-visual;text-align:center;
  font-family:$font-num;font-variant-numeric:tabular-nums lining-nums;
  font-size:$fs-qty;font-weight:$fw-semibold;color:$gray-900;}
/* 底部固定栏：必须同时处理安全区 */
.bottom-bar{position:fixed;left:0;right:0;bottom:0;z-index:90;
  background:$bg-surface;border-top:2rpx solid $border-subtle;
  padding:16rpx $page-pad calc(16rpx + #{$safe-bottom});
  padding-bottom:calc(16rpx + #{$safe-bottom-max});}
.page--has-bottom-bar{padding-bottom:calc(#{$bottom-bar-h} + #{$safe-bottom-max} + 32rpx);}
```

`App.vue` 运行期 CSS 变量（可选，用于动态主题）：

```css
/* App.vue <style> —— 供需要 var() 的场景（动态主题/插件），值与 uni.scss 一致 */
page{
  --brand-600:#0A72E0; --brand-500:#2086F0; --brand-50:#F1F8FF;
  --amber-500:#F5A524; --promo-500:#FF7A1A;
  --success-500:#12A150; --danger-500:#E5484D;
  --text-1:#16202C; --text-3:#4A5665; --text-4:#6B7887;
  --border-subtle:#E6ECF2; --bg-page:#F4F7FA; --bg-surface:#FFFFFF;
  background:var(--bg-page);color:var(--text-1);
  font-family:-apple-system,BlinkMacSystemFont,"HarmonyOS Sans SC","PingFang SC","Hiragino Sans GB","Microsoft YaHei",sans-serif;
  font-size:28rpx;
}
```

---

## 4. `app-uniapp` 四个核心门面页

> 通用：页面底色 `$bg-page`；页面左右 `24rpx`；卡片圆角 `24rpx`、内边距 `24rpx`、卡片间距 `16rpx`；自定义导航栏高 `88rpx`（状态栏用 `uni.getSystemInfo().statusBarHeight` 动态补）；所有可点元素热区 `≥ 88rpx`；有底部固定栏的页面必须加 `.page--has-bottom-bar`。

### ① 订货首页

```
┌──────────────────────────────────────────┐ 状态栏
│ 🏪 幸福便利店（城东店）  ▾   🔔 3        │ 门店切换顶条 88rpx
├──────────────────────────────────────────┤
│ 🔍 搜索饮料名称 / 扫码                    │ 搜索 72rpx，圆角 full，底 #F4F7FA
├──────────────────────────────────────────┤
│ ⚠ 门店未认证，暂无法查看批发价             │ 未认证条 96rpx，amber-50 底
│    上传营业执照即可解锁     [申请认证 →]   │ 字 amber-700，CTA 胶囊 56rpx 高
├──────────────────────────────────────────┤
│ 常购清单                    全部 >        │ 区块标题 32rpx/600
│ ┌────────┐ ┌────────┐ ┌────────┐        │ 横滑，item 200×248rpx
│ │ 农夫山泉│ │ 怡宝   │ │ 可口可乐│  ...   │
│ │ 550ml×24│ │ 555ml×24│ │ 330ml×24│       │
│ │ ¥42.00  │ │ ¥36.50 │ │ ¥58.00 │        │ 金额 36rpx/600 num
│ │  [−] 2 [+]│ │[−] 0 [+]│ │[−] 1 [+]│      │ 步进器
│ └────────┘ └────────┘ └────────┘        │
├──────────────────────────────────────────┤
│ 热销整箱                    换一批 ↻      │
│ ┌─────────────┐ ┌─────────────┐          │ 双列 343rpx，卡间距 16rpx
│ │ [图 343×343]│ │ [图]        │          │
│ │ 满赠 买10送1│ │ 热销        │          │ 徽章左上角绝对定位
│ │ 农夫山泉 24箱│ │ 怡宝 24箱   │          │ 标题 28rpx/500 最多 2 行
│ │ ¥42.00/箱   │ │ ¥36.50/箱   │          │ 金额 44rpx/600 + /箱 22rpx
│ │  划线 ¥48.00│ │             │          │
│ │ [−]  2  [+] │ │ [−]  0  [+] │          │ 步进器贴卡片底
│ └─────────────┘ └─────────────┘          │
├──────────────────────────────────────────┤
│  首页   订单   消息   我的                │ tabBar 100rpx + 安全区
└──────────────────────────────────────────┘
```

| 元素 | 规格 |
|---|---|
| 门店切换顶条 | 高 `88rpx`；左：门店 icon `40rpx` + 门店名 `32rpx/600`（超 12 字省略）+ 下拉箭头；右：消息铃铛 `88×88rpx` 热区 + 红点 `16rpx`（`danger-500`，仅数字 ≤99）。点击整条可切换门店（多门店老板） |
| 搜索框 | 高 `72rpx`，圆角 `36rpx`，底 `$gray-50`，占位符 `$text-disabled` `26rpx`；右侧扫码 icon `88rpx` 热区 |
| **未认证条** | 满宽（负 margin 抵消页面边距），高 `96rpx`，底 `$amber-50`，左 4rpx `$amber-500` 竖条；主文案 `26rpx/600 $amber-700`「门店未认证，暂无法查看批发价」；副文案 `22rpx $text-3`；右侧 CTA 胶囊高 `56rpx`、圆角 `28rpx`、底 `$amber-500` 白字 `24rpx/600`，热区 `88rpx`。**未认证时商品卡价格位显示 `??.?`（`$text-disabled`，`num` 字体）+「认证后可见」`20rpx`**，不得显示 0 或隐藏价格 |
| 常购快捷区 | 区块标题 `32rpx/600` + 右侧「全部 >」`24rpx $brand-600`；横向 `scroll-view`，item `200×248rpx`，间距 `16rpx`，`scroll-snap-type:x mandatory`；item 内：图 `200×200rpx` 圆角 `16rpx` → 品名 `26rpx/500` 单行 → 规格 `22rpx $text-4` → 金额 `36rpx/600 num` → 步进器（按钮视觉 `48rpx`，热区 `88rpx`） |
| 双列商品卡 | 宽 `343rpx`，圆角 `24rpx`，内边距 `16rpx`；图 `311×311rpx`（正方形裁切，`mode=aspectFill`）；徽章绝对定位左上 `12rpx`；品名 `28rpx/500 $text-1` 最多 2 行（`line-height 40rpx`）；规格 `22rpx $text-4`；价格行：金额 `44rpx/600 $gray-900 num` + 「/箱」`22rpx $text-4` + 划线价 `22rpx $text-disabled`；底部步进器右对齐，按钮视觉 `56rpx`、热区 `88rpx`、数字框 `96rpx` |
| 单列商品卡（搜索结果/大图模式） | 宽 `702rpx`，左图 `200×200rpx` + 右侧信息区；价格与步进器同双列规格 |
| 加载/空态 | 骨架屏（灰块 `8rpx` 呼吸动画）；空态居中 `240rpx` 插画 + `26rpx $text-4` 文案 + 「去逛逛」ghost 按钮 |

### ② 整箱商品详情页

```
┌──────────────────────────────────────────┐
│ ‹        商品详情              ⋯  分享     │ 导航 88rpx（透明→滚动态白底）
├──────────────────────────────────────────┤
│                                          │
│        [ 图集 750×750 swiper ]            │ 指示器：底部居中，当前点 32×8rpx 胶囊
│                                          │
├──────────────────────────────────────────┤
│ 农夫山泉饮用天然水 550ml×24瓶/箱          │ 标题 40rpx/600 最多 2 行
│ 整箱 · 24 瓶 · 规格 550ml                 │ 副标 24rpx $text-4
│                                          │
│ ¥42.00  /箱        划线 ¥48.00   省 ¥6.00 │ 价格行：44rpx/600 num
│ ┌──────────────────────────────────────┐ │
│ │ 专属价  ¥42.00  门店专属 · 生效中      │ │ 4 级专属价横条（当前命中）
│ │ 阶梯价  10箱起 ¥40.00 · 50箱起 ¥38.00 │ │ 横向 scroll，每格 240rpx
│ │ 等级价  A级 ¥43.50 · B级 ¥44.00      │ │
│ │ 基础价  ¥48.00                       │ │
│ └──────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ │
│ │ 满赠  买 10 箱送 1 箱 · 再加 3 箱即可 │ │ 满赠条，promo-50 底
│ └──────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ │
│ │ 📍 城东店 · 浙江省杭州市 · 可售        │ │ 区域可售状态
│ │    库存充足 · 明日可达                │ │
│ └──────────────────────────────────────┘ │
├──────────────────────────────────────────┤
│ 图文详情 / 规格参数 / 售后说明（tab）     │
├──────────────────────────────────────────┤
│ [−]  2  [+]        已选 2 箱  ¥84.00      │ 底部固定栏 120rpx + 安全区
│                    [ 去结算 ]             │ 主按钮 240×88rpx
└──────────────────────────────────────────┘
```

| 元素 | 规格 |
|---|---|
| 图集 | `swiper` 宽 `750rpx` 高 `750rpx`（正方形）；`indicator-dots` 自定义：当前点 `32×8rpx` 圆角 `4rpx` `$brand-600`，其余 `8×8rpx` 圆点 `rgba(255,255,255,.6)`；双指缩放 `scale`；第一张图左上角放「满赠」实心徽章 |
| 标题区 | 品名 `40rpx/600 $text-1`，`line-height 52rpx`，最多 2 行；副标（整箱·瓶数·规格）`24rpx $text-4`，间距 `8rpx` |
| 价格行 | 现价 `44rpx/600 $gray-900 num`；「/箱」`22rpx $text-4`；划线价 `24rpx $text-disabled` `text-decoration:line-through`；省钱标签 `24rpx $promo-500` |
| **4 级专属价 / 阶梯价横条** | 标题「价格说明」`26rpx/600`；横向 `scroll-view`，每格宽 `240rpx`、高 `132rpx`、圆角 `16rpx`、间距 `12rpx`；格内：级别名 `22rpx $text-4` → 价 `36rpx/600 num` → 说明 `20rpx $text-4`（如「10 箱起」）。**当前命中格**：`2rpx $brand-600` 描边 + `$brand-50` 底 + 右上角 `28rpx` 品牌对勾；未命中格：`2rpx $border-subtle` + 白底。顺序固定：`单店专属价 > 等级/区域价 > 整箱阶梯价 > 整箱基础价`，当前生效级别必须排第一位并高亮 |
| 满赠条 | 高 `88rpx`，圆角 `16rpx`，底 `$promo-50`，左 `4rpx $promo-500` 竖条；「满赠」实心徽章 + 文案 `26rpx $text-2`；右侧「再加 N 箱即可」`24rpx $promo-600` + 箭头 |
| 区域可售状态 | 高 `112rpx` 圆角 `16rpx` 底 `$gray-50`；定位 icon `32rpx $brand-600` + 门店名 `28rpx/500` + 地区 `24rpx $text-4`；右侧状态：可售 → `badge-done`「可售」；不可售 → `badge-scrap`「本区域限售」+ 底部一行 `22rpx $danger-700`「该商品在您所在区域禁售，可联系业务员」；库存紧张 → `badge-wait`「库存紧张」 |
| 详情 tab | 吸顶 tab 高 `88rpx`，3 项：图文详情 / 规格参数 / 售后说明；选中态下方 `4rpx $brand-600` 指示条 + `28rpx/600 $brand-600` |
| 底部固定栏 | 高 `120rpx` + `env(safe-area-inset-bottom)`；左：步进器（按钮视觉 `56rpx`、热区 `88rpx`、数字 `96rpx` `36rpx/600 num`）；中：「已选 N 箱」`22rpx $text-4` + 合计「¥84.00」`36rpx/600 num`；右：主按钮 `240×88rpx` 圆角 `16rpx` `$brand-600` + `$shadow-brand`「去结算」`30rpx/600`。**数量为 0 时按钮置灰 `.is-disabled` 且文案变「请选择箱数」** |
| 不可售态 | 底部主按钮替换为 ghost「到货通知我」；步进器隐藏 |

### ③ 结算 & 模式 A 代下单确认卡片

```
┌──────────────────────────────────────────┐
│ ‹              确认订单                    │
├──────────────────────────────────────────┤
│ ┌──────────────────────────────────────┐ │
│ │ 📍 幸福便利店（城东店）                │ │ 收货卡 112rpx
│ │    张老板 138****8888                 │ │ 电话掩码
│ │    杭州市江干区XX路88号               │ │
│ └──────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ │
│ │ 农夫山泉 550ml×24      ×2   ¥84.00    │ │ 商品清单（可折叠）
│ │ 怡宝 555ml×24          ×1   ¥36.50    │ │ 金额右对齐 num
│ │ 满赠 赠 农夫山泉 ×1     ¥0.00          │ │ 赠品行 promo-50 底
│ │ ──────────────────────────────────── │ │
│ │ 商品合计 ¥120.50   运费 ¥0.00          │ │
│ │ 应付总额            ¥120.50           │ │ 44rpx/600 num
│ └──────────────────────────────────────┘ │
│                                          │
│ 选择结算方式                              │ 标题 32rpx/600
│ ┌──────────────────────────────────────┐ │
│ │ ✓ 现结                    立即支付     │ │ 选中：2rpx brand-600 + brand-50
│ │   微信 / 支付宝 / 对公转账            │ │ 描述 24rpx $text-3
│ │   支付后进入待配货                     │ │
│ └──────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ │
│ │   赊销（月结）             次月 15 号还 │ │ 未选中：2rpx border-subtle
│ │   可用额度 ¥8,000.00 / ¥20,000.00     │ │ 额度条 8rpx 高进度
│ │   本单占用 ¥120.50 → 剩余 ¥7,879.50   │ │ 数字 num
│ │   ⚠ 逾期将锁定账户，暂停赊销下单        │ │ 22rpx $amber-700
│ └──────────────────────────────────────┘ │
├──────────────────────────────────────────┤
│ 应付 ¥120.50          [ 提交订单 ]        │ 底部固定栏
└──────────────────────────────────────────┘
```

| 元素 | 规格 |
|---|---|
| 收货卡 | 高 `112rpx`，圆角 `24rpx`，白底；门店名 `30rpx/600`；联系人 + 掩码电话 `24rpx $text-3`；地址 `24rpx $text-3` 最多 2 行；右侧「修改」`24rpx $brand-600`（热区 `88rpx`） |
| 商品清单 | 每行高 `72rpx`：品名 `28rpx $text-1` + 规格 `22rpx $text-4` / 「×N」`26rpx $text-3 num` / 小计 `30rpx/600 num` 右对齐；赠品行底 `$promo-50`、「赠」徽章实心；超过 3 行折叠为「展开全部 N 件 ▾」 |
| 金额汇总 | 分割线 `2rpx $border-subtle`；「商品合计 / 运费 / 优惠」`26rpx $text-3` 左 + 金额右对齐 `28rpx num`；「应付总额」`30rpx/600` + 金额 `44rpx/600 $gray-900 num` |
| **结算方式对比卡** | 两张卡**上下堆叠**（不并排，避免小屏挤压），每张宽 `702rpx`、最小高 `176rpx`、圆角 `24rpx`、内边距 `24rpx`、间距 `16rpx`。**选中态**：`4rpx $brand-600` 描边 + `$brand-50` 底 + 左上角 `40rpx` 品牌对勾（`$brand-600` 实心圆 + 白勾）；**未选中**：`2rpx $border-subtle` + 白底 + 空心圆。卡内：标题 `32rpx/600` + 右侧标签（现结「立即支付」/ 赊销「次月 15 号还」）+ 描述 `24rpx $text-3` + 关键数字区 |
| 赊销卡关键数字区 | 「可用额度」`¥8,000.00 / ¥20,000.00`（`32rpx/600 num` + `22rpx $text-4` 分母）；额度条高 `8rpx` 圆角 `4rpx`，底 `$gray-200`，已用段 `$brand-600`，**占用后超 90% 变 `$warning-500`、超 100% 变 `$danger-500`**；「本单占用 → 剩余」`26rpx` 数字 `num`；风险提示行 `22rpx $amber-700`「逾期将锁定账户，暂停赊销下单」 |
| 赊销不可用态 | 卡片整体 `opacity .5` + 右上角 `badge-frozen`/`badge-overdue`；底部一行 `24rpx $danger-700` 说明原因（账户已冻结/逾期锁定/额度不足）；点击整卡弹 toast 说明，不可选中 |
| **价格变动强拦截弹窗** | 居中模态，宽 `622rpx`，圆角 `32rpx`，白底，`$shadow-lg`，遮罩 `rgba(14,20,28,.55)`；头部 `48rpx` 警示 icon（`$warning-500`，`64rpx`）+ 标题「价格已变动」`36rpx/600`；正文「以下商品价格已调整，请确认后重新提交」`26rpx $text-3`；对比表 3 列（商品 / 原价 / 现价），表头 `22rpx $text-4`，原价 `28rpx $text-disabled` 删除线 `num`，现价 `32rpx/600 $danger-500 num`（**涨价标红↑、降价标绿↓**）；底部双按钮：ghost「取消订单」+ primary「接受新价格」，各 `288×88rpx`，间距 `16rpx`；**禁止提供「不再提示」**。库存不足/商品下架用同弹窗，标题改「商品已变化」并列出不可购项 |
| 代下单（模式 A）确认卡 | 顶部一条 `88rpx` 高 banner：`$brand-50` 底 + 「业务员代下单 · 待老板确认」`26rpx/600 $brand-700` + 业务员姓名 `24rpx`；订单卡片右上角放 `badge-wait`「待确认」；底部固定栏主按钮文案改为「发送给老板确认」，次按钮「我先核对」；分享卡片（生成给老板的链接）用 `750×980rpx` 海报：门店名 + 商品清单 + 应付总额 `52rpx/600 num` + 「老板确认后生效」`24rpx` + 二维码 `280rpx` |
| 底部固定栏 | 高 `120rpx` + 安全区；左「应付」`24rpx $text-4` + 金额 `44rpx/600 num`；右主按钮 `320×88rpx`；提交中 loading + 防重复点击（按钮 `disabled`） |

### ④ 我的 / 业务员工作台（双角色平滑切换）

```
┌──────────────────────────────────────────┐
│        我的                                │
│ ┌──────────────────────────────────────┐ │
│ │  [ 门店老板 ]   [ 业务员 ]              │ │ 角色切换 segmented 80rpx
│ └──────────────────────────────────────┘ │
│  ┌────┐ 张老板                            │ 用户卡
│  │头像│ 138****8888 · 幸福便利店（城东店） │
│  └────┘                      [切换门店 ▾] │
├──────────────────────────────────────────┤
│ ══ 门店老板视角 ══════════════════════════ │
│ ┌──────────────────────────────────────┐ │
│ │ 赊销额度                               │ │ 额度卡 240rpx
│ │ ¥8,000.00            可用 / ¥20,000   │ │ 52rpx/600 num
│ │ ▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░  已用 60%         │ │
│ │ 本月账单 ¥3,200.00 · 次月 15 号到期     │ │
│ │ [ 立即还款 ]        [ 账单明细 ]        │ │ 双按钮
│ └──────────────────────────────────────┘ │
│ ┌────┐ ┌────┐ ┌────┐ ┌────┐             │ 快捷宫格 4 列
│ │待付款│ │待配货│ │待收货│ │售后 │             │
│ │  2   │ │  5   │ │  1   │ │ 0  │             │ 数字 36rpx/600 num
│ └────┘ └────┘ └────┘ └────┘             │
│ 常购订单                    全部 >        │
│ ┌──────────────────────────────────────┐ │
│ │ 农夫山泉 550ml×24 ×2      ¥84.00      │ │
│ │ 2026-12-28 · 已完成          [再来一单]│ │
│ └──────────────────────────────────────┘ │
├──────────────────────────────────────────┤
│ ══ 业务员视角 ════════════════════════════ │
│ ┌──────────────────────────────────────┐ │
│ │           ╭──────────╮                │ │ 打卡大按钮 200rpx 圆
│ │           │   打卡   │                │ │ brand-600 + shadow-brand
│ │           ╰──────────╯                │ │
│ │   距离门店 128 米 · 允许 500 米         │ │ 24rpx $text-3
│ └──────────────────────────────────────┘ │
│ ┌─────────────┐ ┌─────────────┐          │
│ │ 今日拜访 3/8 │ │ 待跟进 5 家  │          │ KPI 双卡
│ └─────────────┘ └─────────────┘          │
│ 待跟进门店                  全部 >        │
│ ┌──────────────────────────────────────┐ │
│ │ 幸福便利店（城东店）      距上次 12 天 │ │
│ │ 上次拜访：未成交 · 建议回访    [导航] │ │
│ └──────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ │
│ │ 推广收益          ¥1,280.00 可提现     │ │ 收益卡
│ │ 待结算 ¥420.00 · 累计 ¥12,400.00       │ │
│ │ [ 申请提现 ]                          │ │
│ └──────────────────────────────────────┘ │
└──────────────────────────────────────────┘
```

| 元素 | 规格 |
|---|---|
| **角色切换 segmented** | 宽 `702rpx`、高 `80rpx`、圆角 `40rpx`、底 `$gray-100`、内边距 `8rpx`；两段等宽，选中段白底 + `$shadow-sm` + `28rpx/600 $brand-600`，未选中 `28rpx/500 $text-3`；切换用 `150ms` 滑块位移（`--ease-in-out`）。**仅当账号同时具备 `OWNER` 与 `SALESMAN` 角色时显示**；单角色账号隐藏切换器，直接进对应视角。切换后记住上次视角（`uni.setStorageSync('lastRoleView')`） |
| 用户卡 | 头像 `96rpx` 圆；姓名 `34rpx/600`；手机号掩码 + 门店 `24rpx $text-3`；右侧「切换门店」ghost 胶囊 `56rpx` 高（热区 `88rpx`） |
| 赊销额度卡 | 高 `240rpx`，圆角 `32rpx`，底 `$brand-600`（**全页唯一实心品牌色块**，提升信任感与识别度），文字全白；「赊销额度」`24rpx rgba(255,255,255,.8)`；可用金额 `52rpx/700 num`；分母 `24rpx rgba(255,255,255,.7)`；进度条高 `12rpx` 圆角 `6rpx`，底 `rgba(255,255,255,.25)`，已用段白色；「本月账单 · 次月 15 号到期」`24rpx`；双按钮：白底 `$brand-600` 字「立即还款」+ 半透明白底白字「账单明细」，各 `320×80rpx`（热区 `88rpx`）。**账户冻结/逾期锁定时**：卡片底变 `$danger-500`，顶部叠加 `badge` 说明，按钮改「查看原因」 |
| 快捷宫格 | 4 列等宽，每格 `168×144rpx`；图标 `48rpx` + 名称 `24rpx $text-3` + 数字 `36rpx/600 num`；有未处理项时右上角红点 `16rpx`；热区整格 |
| 常购订单卡 | 每行高 `144rpx`：品名 + 规格 `28rpx/500`；日期 + 状态徽章 `22rpx`；金额右对齐 `32rpx/600 num`；右侧「再来一单」ghost 按钮 `160×72rpx`（热区 `88rpx`） |
| **打卡大按钮** | 直径 `200rpx` 圆，底 `$brand-600`，`$shadow-brand`，白字「打卡」`40rpx/600`；外圈 `240rpx` 虚线环 `2rpx $brand-200`；按下 `scale(.96)`；打卡中显示环形 loading + 「定位中…」；成功后整圈变 `$success-500` 并显示「已打卡 09:12」。下方状态行 `24rpx $text-3`「距离门店 128 米 · 允许 500 米」；**超阈值时变 `$warning-500` 并提示「超出范围，需填写异常说明」**；定位失败降级为「手动选点」ghost 按钮（仅在 `mp_location_mode` 允许时出现） |
| KPI 双卡 | 两张 `343×128rpx`，白底圆角 `24rpx`；标题 `24rpx $text-4`；数值 `44rpx/600 num`；副文案 `22rpx $text-4`（如「今日 3 / 计划 8」） |
| 待跟进门店卡 | 每行高 `160rpx`：门店名 `30rpx/600` + 距上次拜访 `24rpx $warning-500`（>7 天）或 `$text-4`；上次拜访结果 `24rpx $text-3`；建议动作 `22rpx $brand-700`；右侧「导航」icon 按钮 `88×88rpx` 热区 |
| 推广收益卡 | 高 `208rpx`，白底 + `2rpx $border-subtle`；「推广收益」`24rpx $text-4`；可提现 `44rpx/600 $gray-900 num` + 「可提现」`22rpx $success-700`；待结算 / 累计 `24rpx $text-3 num`；「申请提现」primary 按钮 `240×80rpx`（热区 `88rpx`）；**存在在途退货/未完结冲销时按钮置灰 + 提示「有待处理退货，暂不可提现」`22rpx $amber-700`**；可提现为负数时金额显示 `$danger-500` + 「待追偿」`badge-scrap` |

---

## 5. 交付与验收清单

| # | 检查项 |
|---|---|
| 1 | `tokens.css` / `uni.scss` 与本文件逐值一致；代码中无颜色字面量（除本文件与组件内引用 Token） |
| 2 | 所有金额/箱数/单号元素带 `.num` / `.num-money`，列表中右对齐；PC 端 `font-variant-numeric` 生效（Chrome DevTools 可见 `tnum`） |
| 3 | 11 个业务状态徽章全部按 §1.5 配色，实心仅 4 个（逾期锁定/人工冻结/满赠/报损） |
| 4 | App 端所有可点元素热区 ≥ 88×88rpx（用 Chrome 设备模式量测 `getBoundingClientRect`） |
| 5 | 4 个门面页在 iPhone SE（375×667）、iPhone 15 Pro（393×852）、Android 1080p（360×780）三种视口下无横向滚动、无文字截断 |
| 6 | 底部固定栏在 iOS 全面屏（安全区 34pt）下按钮不被 Home Indicator 遮挡；Android 无安全区时 `env()` 返回 0 不留多余空白 |
| 7 | 强光可读性：正文 `$text-1` on `$bg-surface` 对比度 ≥ 12:1；徽章文字对底色 ≥ 4.5:1；主按钮白字对 `$brand-600` ≥ 4.5:1 |
| 8 | 未认证门店的商品价格位显示 `??.?` + 「认证后可见」，不显示 0、不隐藏整块价格区 |
| 9 | 价格变动弹窗不可关闭（无右上角 ×、无「不再提示」），仅「取消订单 / 接受新价格」两个出口 |
| 10 | 无紫蓝渐变、无纯黑阴影、无 `red`/`green` 原色；阴影统一 `rgba(14,20,28,·)` |
| 11 | 角色切换器仅在双角色账号出现；切换后视角记忆生效 |
| 12 | 财务方向配色：金额增加=红、减少=绿（`.num--up` / `.num--down`） |

---

## 6. 待拍板项（需业务/前端确认后回写本文件）

1. **未认证门店的价格占位**：现方案 `??.?` + 「认证后可见」。若业务要求「完全隐藏价格区」，需同步改 `app-uniapp` 商品卡与详情页布局。
2. **赊销额度卡是否用实心品牌色**：现方案为「我的」页唯一实心色块（识别度优先）。若设计评审认为过重，备选为白底 + `4rpx $brand-600` 顶部条 + 进度条品牌色。
3. **打卡按钮外圈虚线环**：现方案用于强化「可点击」暗示，若外勤场景反馈干扰，可移除只保留 `200rpx` 圆 + 投影。
4. **暗色模式**：本规范明确不做。若后续 App 端强需求，需新增一套中性灰与语义色映射表（品牌色与徽章色可复用，仅中性灰需反相）。
