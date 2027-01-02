/** 业务状态中文标签与 M4 徽章类映射（枚举值以 docs/03-ENUMS-AND-ERRORS.md 为准） */
export const STATUS_LABELS: Record<string, string> = {
  // 订单
  WAIT_PAY: '待付款',
  WAIT_OWNER_CONFIRM: '待确认',
  PAID_WAIT_PICK: '待配货',
  PICKING: '配货中',
  SHIPPED: '已发货',
  RECEIVED: '已收货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  // 售后
  PENDING: '待处理',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  GOODS_RECEIVED: '已收货',
  // 支付/对公
  PAYING: '支付中',
  SUCCESS: '成功',
  FAILED: '失败',
  CLOSED: '已关闭',
  WAIT_VERIFY: '待核销',
  VERIFIED: '已核销',
  NOT_REQUIRED: '无需核销',
  // 账户/账单
  NORMAL: '正常',
  FROZEN: '人工冻结',
  OVERDUE_LOCKED: '逾期锁定',
  WAIT_REPAYMENT: '待还款',
  PART_PAID: '部分还款',
  SETTLED: '已结清',
  // 提现
  PENDING_REVIEW: '待审核',
  PAID: '已打款',
  // 拜访
  // 发票
  SUBMITTED: '已提交',
  PROCESSING: '处理中',
  ISSUED: '已开票',
  RED_FLUSHED: '已红冲',
  // 仓储/调拨
  ENABLED: '启用',
  DISABLED: '停用',
  WAIT_SHIP: '待调出',
  IN_TRANSIT: '在途中',
  // 赠品欠款
  UNPAID: '未结',
  OFFSET: '已冲抵',
  // 商品
  ON_SHELF: '已上架',
  OFF_SHELF: '已下架',
  ACTIVE: '正常',
  // 规则
  PROPORTIONAL: '按比例扣回',
  FULL_ORDER: '整单全扣',
  GIFT: '赠品',
  NORMAL_ITEM: '正常'
}

const BADGE_CLASS: Record<string, string> = {
  WAIT_PAY: 'badge--wait',
  WAIT_OWNER_CONFIRM: 'badge--wait',
  PAID_WAIT_PICK: 'badge--fulfill',
  PICKING: 'badge--fulfill',
  SHIPPED: 'badge--ship',
  RECEIVED: 'badge--done',
  COMPLETED: 'badge--done',
  CANCELLED: 'badge--void',
  REFUNDED: 'badge--void',
  REFUNDING: 'badge--wait',
  PENDING: 'badge--wait',
  APPROVED: 'badge--ship',
  REJECTED: 'badge--void',
  GOODS_RECEIVED: 'badge--fulfill',
  PAYING: 'badge--wait',
  SUCCESS: 'badge--done',
  FAILED: 'badge--danger',
  CLOSED: 'badge--void',
  WAIT_VERIFY: 'badge--wait',
  VERIFIED: 'badge--done',
  NOT_REQUIRED: 'badge--neutral',
  NORMAL: 'badge--done',
  FROZEN: 'badge--frozen badge--solid',
  OVERDUE_LOCKED: 'badge--overdue badge--solid',
  WAIT_REPAYMENT: 'badge--wait',
  PART_PAID: 'badge--fulfill',
  SETTLED: 'badge--done',
  PENDING_REVIEW: 'badge--wait',
  PAID: 'badge--done',
  SUBMITTED: 'badge--wait',
  PROCESSING: 'badge--fulfill',
  ISSUED: 'badge--done',
  RED_FLUSHED: 'badge--scrap',
  ENABLED: 'badge--done',
  DISABLED: 'badge--void',
  WAIT_SHIP: 'badge--wait',
  IN_TRANSIT: 'badge--fulfill',
  UNPAID: 'badge--wait',
  OFFSET: 'badge--fulfill',
  ON_SHELF: 'badge--done',
  OFF_SHELF: 'badge--void',
  ACTIVE: 'badge--done',
  PROPORTIONAL: 'badge--info',
  FULL_ORDER: 'badge--warn',
  GIFT: 'badge--gift badge--solid',
  SCRAP_STOCK: 'badge--scrap',
  GOOD_STOCK: 'badge--done'
}

export function statusLabel(status: string | null | undefined, fallback = '—'): string {
  if (!status) {
    return fallback
  }
  return STATUS_LABELS[status] ?? status
}

export function statusBadgeClass(status: string | null | undefined): string {
  if (!status) {
    return 'badge--neutral'
  }
  return BADGE_CLASS[status] ?? 'badge--neutral'
}

export const ORDER_STATUS_OPTIONS = [
  'WAIT_PAY',
  'WAIT_OWNER_CONFIRM',
  'PAID_WAIT_PICK',
  'PICKING',
  'SHIPPED',
  'RECEIVED',
  'COMPLETED',
  'CANCELLED',
  'REFUNDING',
  'REFUNDED'
]

export const RETURN_STATUS_OPTIONS = ['PENDING', 'APPROVED', 'GOODS_RECEIVED', 'COMPLETED', 'REJECTED', 'CANCELLED']

export const LOG_TYPE_LABELS: Record<string, string> = {
  PURCHASE_IN: '采购/期初入库',
  ORDER_LOCK: '订单锁库',
  ORDER_RELEASE: '释放锁库',
  ORDER_OUT: '订单出库',
  RETURN_GOOD_IN: '退货良品入库',
  RETURN_SCRAP_IN: '退货报损入库',
  TRANSFER_OUT: '调拨出库',
  TRANSFER_IN: '调拨入库',
  ADJUST: '盘点调整'
}
