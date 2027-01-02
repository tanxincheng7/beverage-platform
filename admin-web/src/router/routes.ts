import type { RouteRecordRaw } from 'vue-router'
import { ROLE } from '@/types/auth'

/**
 * 布局内业务路由与侧边栏菜单配置：roles 与后端 @SaCheckRole 角色矩阵对齐（空表示全部已登录角色）。
 * 所有页面均对接真实后端接口，不含占位页。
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
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.SALES_MANAGER]
    }
  },
  {
    path: 'products/categories',
    name: 'CategoryManagement',
    component: () => import('@/views/products/CategoryManagement.vue'),
    meta: { title: '商品分类', icon: 'Menu', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'products/spus',
    name: 'SpuManagement',
    component: () => import('@/views/products/SpuManagement.vue'),
    meta: { title: 'SPU 管理', icon: 'Goods', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'products/skus',
    name: 'SkuManagement',
    component: () => import('@/views/products/SkuManagement.vue'),
    meta: { title: '整箱 SKU 管理', icon: 'Box', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'products/area-rules',
    name: 'AreaRuleManagement',
    component: () => import('@/views/products/AreaRuleManagement.vue'),
    meta: { title: '区域限售规则', icon: 'Location', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'products/prices',
    name: 'PriceManagement',
    component: () => import('@/views/products/PriceManagement.vue'),
    meta: { title: '专属价格配置', icon: 'PriceTag', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'products/promo-rules',
    name: 'PromoRuleManagement',
    component: () => import('@/views/products/PromoRuleManagement.vue'),
    meta: { title: '买赠/满赠规则', icon: 'Present', group: '商品与价格', groupOrder: 3, roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN] }
  },
  {
    path: 'warehouse',
    name: 'WarehouseManagement',
    component: () => import('@/views/warehouse/WarehouseManagement.vue'),
    meta: {
      title: '仓储与库存',
      icon: 'House',
      group: '仓储与订单',
      groupOrder: 4,
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE]
    }
  },
  {
    path: 'orders',
    name: 'OrderManagement',
    component: () => import('@/views/orders/OrderManagement.vue'),
    meta: {
      title: '订单与三联送货单',
      icon: 'Tickets',
      group: '仓储与订单',
      groupOrder: 4,
      // FINANCE 仅可查看订单分页列表；详情/履约/打印按钮在前端按角色隐藏，后端接口同样校验角色
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE, ROLE.FINANCE]
    }
  },
  {
    path: 'returns',
    name: 'ReturnManagement',
    component: () => import('@/views/returns/ReturnManagement.vue'),
    meta: {
      title: '售后与赠品欠款',
      icon: 'RefreshLeft',
      group: '仓储与订单',
      groupOrder: 4,
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE, ROLE.FINANCE]
    }
  },
  {
    path: 'payments',
    name: 'OfflinePaymentReview',
    component: () => import('@/views/payments/OfflinePaymentReview.vue'),
    meta: {
      title: '对公转账回单核销',
      icon: 'CreditCard',
      group: '资金与分销',
      groupOrder: 5,
      roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
    }
  },
  {
    path: 'credit',
    name: 'CreditManagement',
    component: () => import('@/views/credit/CreditManagement.vue'),
    meta: {
      title: '月结赊销与预存款',
      icon: 'Wallet',
      group: '资金与分销',
      groupOrder: 5,
      roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
    }
  },
  {
    path: 'dist',
    name: 'DistManagement',
    component: () => import('@/views/distribution/DistManagement.vue'),
    meta: {
      title: '分销与提现',
      icon: 'Share',
      group: '资金与分销',
      groupOrder: 5,
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.FINANCE]
    }
  },
  {
    path: 'sfa',
    name: 'SfaManagement',
    component: () => import('@/views/sfa/SfaManagement.vue'),
    meta: {
      title: '外勤拜访',
      icon: 'MapLocation',
      group: '外勤与票据',
      groupOrder: 6,
      roles: [ROLE.SUPER_ADMIN, ROLE.SALES_MANAGER]
    }
  },
  {
    path: 'invoices',
    name: 'InvoiceManagement',
    component: () => import('@/views/invoice/InvoiceManagement.vue'),
    meta: {
      title: '发票与红冲',
      icon: 'Document',
      group: '外勤与票据',
      groupOrder: 6,
      roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
    }
  },
  {
    path: 'exports',
    name: 'ExportCenter',
    component: () => import('@/views/exports/ExportCenter.vue'),
    meta: {
      title: 'Excel 导出',
      icon: 'Download',
      group: '外勤与票据',
      groupOrder: 6,
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.FINANCE, ROLE.WAREHOUSE]
    }
  }
]
