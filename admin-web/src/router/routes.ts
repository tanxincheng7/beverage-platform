import type { RouteRecordRaw } from 'vue-router'

/**
 * 布局内业务路由与侧边栏菜单配置：roles 为可见/可访问角色（空表示全部已登录角色）。
 * 占位路由标记 placeholder=true，显示“Task 3.1b 接入”，不伪造任何业务数据或报错页。
 */
export const layoutChildren: RouteRecordRaw[] = [
  {
    path: 'dashboard',
    name: 'Dashboard',
    component: () => import('@/views/DashboardView.vue'),
    meta: { title: '工作台', icon: 'Odometer', group: '工作台', groupOrder: 1 }
  },
  {
    path: 'customers/stores',
    name: 'StoreManagement',
    component: () => import('@/views/customers/StoreManagement.vue'),
    meta: {
      title: '门店管理',
      icon: 'Shop',
      group: '客户管理',
      groupOrder: 2,
      roles: ['SUPER_ADMIN', 'ADMIN', 'SALES_MANAGER']
    }
  },
  {
    path: 'products/categories',
    name: 'CategoryManagement',
    component: () => import('@/views/products/CategoryManagement.vue'),
    meta: {
      title: '商品分类',
      icon: 'Menu',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'products/spus',
    name: 'SpuManagement',
    component: () => import('@/views/products/SpuManagement.vue'),
    meta: {
      title: 'SPU 管理',
      icon: 'Goods',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'products/skus',
    name: 'SkuManagement',
    component: () => import('@/views/products/SkuManagement.vue'),
    meta: {
      title: '整箱 SKU 管理',
      icon: 'Box',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'products/area-rules',
    name: 'AreaRuleManagement',
    component: () => import('@/views/products/AreaRuleManagement.vue'),
    meta: {
      title: '区域限售规则',
      icon: 'Location',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'products/prices',
    name: 'PriceManagement',
    component: () => import('@/views/products/PriceManagement.vue'),
    meta: {
      title: '专属价格配置',
      icon: 'PriceTag',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'products/promo-rules',
    name: 'PromoRuleManagement',
    component: () => import('@/views/products/PromoRuleManagement.vue'),
    meta: {
      title: '买赠/满赠规则',
      icon: 'Present',
      group: '商品与价格',
      groupOrder: 3,
      roles: ['SUPER_ADMIN', 'ADMIN']
    }
  },
  {
    path: 'warehouse',
    name: 'WarehousePlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '仓储与库存',
      icon: 'House',
      group: '仓储与订单',
      groupOrder: 4,
      roles: ['SUPER_ADMIN', 'ADMIN', 'WAREHOUSE'],
      placeholder: true,
      description: '库存查询、锁定/释放/调拨、库存流水（Task 3.1b 接入）'
    }
  },
  {
    path: 'orders',
    name: 'OrderPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '订单与三联单',
      icon: 'Tickets',
      group: '仓储与订单',
      groupOrder: 4,
      roles: ['SUPER_ADMIN', 'ADMIN', 'WAREHOUSE'],
      placeholder: true,
      description: '订单查询、配货/出库、三联送货单打印（Task 3.1b 接入）'
    }
  },
  {
    path: 'returns',
    name: 'ReturnPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '售后与赠品欠款',
      icon: 'RefreshLeft',
      group: '仓储与订单',
      groupOrder: 4,
      roles: ['SUPER_ADMIN', 'ADMIN', 'FINANCE'],
      placeholder: true,
      description: '退货/破损退款审核、赠品欠款与结算（Task 3.1b 接入）'
    }
  },
  {
    path: 'credit',
    name: 'CreditPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '月结赊销与预存款',
      icon: 'Wallet',
      group: '资金与分销',
      groupOrder: 5,
      roles: ['SUPER_ADMIN', 'FINANCE'],
      placeholder: true,
      description: '授信账户、月结账单、还款核销、预存款流水（Task 3.1b 接入）'
    }
  },
  {
    path: 'dist',
    name: 'DistPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '分销与提现',
      icon: 'Share',
      group: '资金与分销',
      groupOrder: 5,
      roles: ['SUPER_ADMIN', 'ADMIN', 'FINANCE'],
      placeholder: true,
      description: '组织树、佣金规则/流水、提现打款审核（Task 3.1b 接入）'
    }
  },
  {
    path: 'sfa',
    name: 'SfaPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '外勤拜访',
      icon: 'MapLocation',
      group: '外勤与票据',
      groupOrder: 6,
      roles: ['SUPER_ADMIN', 'SALES_MANAGER'],
      placeholder: true,
      description: '拜访打卡记录、水印照片审核、门店坐标提报审核（Task 3.1b 接入）'
    }
  },
  {
    path: 'invoices',
    name: 'InvoicePlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: '发票与红冲',
      icon: 'Document',
      group: '外勤与票据',
      groupOrder: 6,
      roles: ['SUPER_ADMIN', 'FINANCE'],
      placeholder: true,
      description: '开票申请受理/出票、红字发票红冲（Task 3.1b 接入）'
    }
  },
  {
    path: 'exports',
    name: 'ExportPlaceholder',
    component: () => import('@/views/PlaceholderView.vue'),
    meta: {
      title: 'Excel 导出',
      icon: 'Download',
      group: '外勤与票据',
      groupOrder: 6,
      roles: ['SUPER_ADMIN', 'ADMIN', 'FINANCE', 'WAREHOUSE'],
      placeholder: true,
      description: '订单/出库/月结对账/逾期账龄/佣金打款 5 张标准 Excel 导出（Task 3.1b 接入）'
    }
  }
]
