export const ROLE_LABELS: Record<string, string> = {
  SUPER_ADMIN: '超级管理员',
  ADMIN: '管理员',
  FINANCE: '财务',
  WAREHOUSE: '仓管',
  SALES_MANAGER: '销售经理',
  SALESMAN: '业务员',
  PROMOTER: '推广员',
  STORE_OWNER: '门店店主',
  STORE_STAFF: '门店店员'
}

const STATUS_LABELS: Record<string, string> = {
  // 订单
  WAIT_OWNER_CONFIRM: '待确认',
  WAIT_PAY: '待付款',
  PAID_WAIT_PICK: '待配货',
  PICKING: '配货中',
  SHIPPED: '已发货',
  RECEIVED: '已收货',
  COMPLETED: '已完成',
  SETTLED: '已结清',
  CANCELLED: '已取消',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  // 门店认证 / 通用
  PENDING: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  // 支付 / 对公 / 结算
  PAYING: '支付中',
  SUCCESS: '成功',
  FAILED: '失败',
  CLOSED: '已关闭',
  WAIT_VERIFY: '待核销',
  VERIFIED: '已核销',
  NOT_REQUIRED: '无需核销',
  // 授信账户
  NORMAL: '正常',
  FROZEN: '人工冻结',
  OVERDUE_LOCKED: '逾期锁定',
  // 售后
  GOODS_RECEIVED: '已收货',
  // 开票
  SUBMITTED: '已提交',
  PROCESSING: '开票中',
  ISSUED: '已开票',
  RED_FLUSHED: '已红冲',
  // 拜访
  PENDING_REVIEW: '待审核',
  // 佣金 / 提现 / 流水
  WAIT_REPAYMENT: '待还款',
  PART_PAID: '部分已还',
  WAIT_AFTER_SALE: '售后期后结算',
  AVAILABLE: '可提现',
  LOCKED_CLAWBACK: '锁定追偿',
  WITHDRAWN: '已提现',
  INVALID: '已失效',
  REVERSAL: '冲正',
  PAID: '已打款',
  PENDING_REVIEW_WITHDRAW: '待审核',
  // 通用启停
  ENABLED: '启用',
  DISABLED: '停用'
}

const STATUS_CLASS: Record<string, string> = {
  WAIT_OWNER_CONFIRM: 'badge-wait',
  WAIT_PAY: 'badge-wait',
  PAID_WAIT_PICK: 'badge-fulfill',
  PICKING: 'badge-fulfill',
  SHIPPED: 'badge-ship',
  RECEIVED: 'badge-done',
  COMPLETED: 'badge-done',
  SETTLED: 'badge-done',
  CANCELLED: 'badge-void',
  REFUNDED: 'badge-void',
  REFUNDING: 'badge-wait',
  PENDING: 'badge-wait',
  APPROVED: 'badge-done',
  REJECTED: 'badge-scrap',
  PAYING: 'badge-wait',
  SUCCESS: 'badge-done',
  FAILED: 'badge-scrap',
  CLOSED: 'badge-void',
  WAIT_VERIFY: 'badge-wait',
  VERIFIED: 'badge-done',
  NOT_REQUIRED: 'badge-void',
  NORMAL: 'badge-done',
  FROZEN: 'badge-frozen',
  OVERDUE_LOCKED: 'badge-overdue',
  PENDING_REVIEW: 'badge-wait',
  GOODS_RECEIVED: 'badge-fulfill',
  SUBMITTED: 'badge-wait',
  PROCESSING: 'badge-wait',
  ISSUED: 'badge-done',
  RED_FLUSHED: 'badge-scrap',
  WAIT_REPAYMENT: 'badge-wait',
  PART_PAID: 'badge-wait',
  WAIT_AFTER_SALE: 'badge-wait',
  AVAILABLE: 'badge-done',
  LOCKED_CLAWBACK: 'badge-scrap',
  WITHDRAWN: 'badge-void',
  INVALID: 'badge-void',
  REVERSAL: 'badge-scrap',
  PAID: 'badge-done',
  ENABLED: 'badge-done',
  DISABLED: 'badge-void'
}

export function statusLabel(status: string | null | undefined, fallback = '—'): string {
  if (!status) {
    return fallback
  }
  if (status === 'PENDING') {
    return '待审核'
  }
  if (status === 'APPROVED') {
    return '已通过'
  }
  return STATUS_LABELS[status] ?? status
}

export function statusClass(status: string | null | undefined): string {
  if (!status) {
    return 'badge-void'
  }
  return STATUS_CLASS[status] ?? 'badge-void'
}

export function roleLabel(role: string): string {
  return ROLE_LABELS[role] ?? role
}

export function permissionLabel(permission: string): string {
  if (permission === 'ORDER_VIEW') return '查看订单'
  if (permission === 'ORDER_PLACE') return '下单'
  return permission
}
