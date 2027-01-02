<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  createCommissionRule,
  createRelation,
  deleteCommissionRule,
  getDistConfig,
  listCommissionRules,
  listRelations,
  listWithdraws,
  payWithdraw,
  rejectWithdraw,
  reparentRelation,
  updateCommissionRule,
  updateDistConfig
} from '@/api/dist'
import type { CommissionRulePayload, CommissionRuleVo, DistConfigVo, RelationVo, WithdrawVo } from '@/types/dist'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'
import { confirmAction } from '@/utils/confirm'
import { idText, isValidId, isValidMoney, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'
import SecureFileLink from '@/components/SecureFileLink.vue'

const auth = useAuthStore()
const canOrg = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))
const canWithdraw = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.FINANCE]))
const canConfig = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))
type DistTab = 'relations' | 'rules' | 'config' | 'withdraws'
const activeTab = ref<DistTab>(canOrg.value ? 'relations' : 'withdraws')

// ==================== 组织关系 ====================
interface RelationNode extends RelationVo {
  children?: RelationNode[]
}

const relationLoading = ref(false)
const relations = ref<RelationVo[]>([])

const relationTree = computed<RelationNode[]>(() => {
  const map = new Map<string, RelationNode>()
  relations.value.forEach((r) => map.set(String(r.id), { ...r }))
  const roots: RelationNode[] = []
  map.forEach((node) => {
    const parentKey = node.parentId === null || node.parentId === undefined ? '' : String(node.parentId)
    if (!parentKey || !map.has(parentKey)) {
      roots.push(node)
    } else {
      const parent = map.get(parentKey)
      if (parent) {
        parent.children = parent.children ?? []
        parent.children.push(node)
      }
    }
  })
  return roots
})

async function fetchRelations(): Promise<void> {
  relationLoading.value = true
  try {
    relations.value = await listRelations()
  } catch {
    // 请求层已提示
  } finally {
    relationLoading.value = false
  }
}

const createRelVisible = ref(false)
const createRelForm = reactive({ userId: '', parentId: '', nodeType: 'USER' })
const submitting = ref(false)

function showCreateRelation(): void {
  createRelForm.userId = ''
  createRelForm.parentId = ''
  createRelForm.nodeType = 'USER'
  createRelVisible.value = true
}

async function submitCreateRelation(): Promise<void> {
  if (!isValidId(createRelForm.userId)) {
    ElMessage.warning('用户 ID 必须为纯数字')
    return
  }
  if (createRelForm.parentId.trim() && !isValidId(createRelForm.parentId)) {
    ElMessage.warning('父节点 ID 必须为纯数字（留空创建根节点）')
    return
  }
  submitting.value = true
  try {
    await createRelation({
      userId: toPayloadId(createRelForm.userId),
      parentId: createRelForm.parentId.trim() ? toPayloadId(createRelForm.parentId) : null,
      nodeType: createRelForm.nodeType
    })
    ElMessage.success('组织节点已创建')
    createRelVisible.value = false
    await fetchRelations()
  } catch {
    // 请求层已提示（如用户已存在节点/层级超限）
  } finally {
    submitting.value = false
  }
}

const reparentVisible = ref(false)
const reparentTarget = ref<RelationVo | null>(null)
const reparentForm = reactive({ newParentId: '' })

function showReparent(row: RelationVo): void {
  reparentTarget.value = row
  reparentForm.newParentId = ''
  reparentVisible.value = true
}

async function submitReparent(): Promise<void> {
  if (!reparentTarget.value) return
  if (reparentForm.newParentId.trim() && !isValidId(reparentForm.newParentId)) {
    ElMessage.warning('目标父节点 ID 必须为纯数字（留空表示迁为根节点）')
    return
  }
  submitting.value = true
  try {
    await reparentRelation(
      toPayloadId(reparentTarget.value.id),
      reparentForm.newParentId.trim() ? toPayloadId(reparentForm.newParentId) : null
    )
    ElMessage.success('组织节点迁移成功')
    reparentVisible.value = false
    await fetchRelations()
  } catch {
    // 请求层已提示（含形成环 409 DIST_409_001 等）
  } finally {
    submitting.value = false
  }
}

// ==================== 推广奖励 / 业务提成规则 ====================
const ruleLoading = ref(false)
const rules = ref<CommissionRuleVo[]>([])
const ruleFilters = reactive({ level: '' as string | number, skuId: '', status: '' })

async function fetchRules(): Promise<void> {
  ruleLoading.value = true
  try {
    const query: { level?: number; skuId?: string | number; status?: string } = {}
    if (ruleFilters.level !== '' && ruleFilters.level !== undefined && ruleFilters.level !== null) {
      query.level = Number(ruleFilters.level)
    }
    if (ruleFilters.skuId.trim() && isValidId(ruleFilters.skuId)) {
      query.skuId = toPayloadId(ruleFilters.skuId)
    }
    if (ruleFilters.status) query.status = ruleFilters.status
    rules.value = await listCommissionRules(query)
  } catch {
    // 请求层已提示
  } finally {
    ruleLoading.value = false
  }
}

const RULE_TYPE_LABELS: Record<string, string> = {
  FIXED_PER_BOX: '按箱固定',
  FIXED_PER_ORDER: '按单固定',
  PERCENT_OF_NET_AMOUNT: '净额比例'
}

const ruleVisible = ref(false)
const ruleEditing = ref<CommissionRuleVo | null>(null)
const ruleForm = reactive<{
  name: string
  scope: string
  skuId: string
  level: number
  ruleType: string
  amount: string
  rate: string
  clawbackPolicy: string
  effectiveStart: string
  effectiveEnd: string
  priority: number
  status: string
  remark: string
}>({
  name: '',
  scope: 'GLOBAL',
  skuId: '',
  level: 1,
  ruleType: 'FIXED_PER_BOX',
  amount: '',
  rate: '',
  clawbackPolicy: 'PROPORTIONAL',
  effectiveStart: '',
  effectiveEnd: '',
  priority: 0,
  status: 'ENABLED',
  remark: ''
})

function showCreateRule(): void {
  ruleEditing.value = null
  ruleForm.name = ''
  ruleForm.scope = 'GLOBAL'
  ruleForm.skuId = ''
  ruleForm.level = 1
  ruleForm.ruleType = 'FIXED_PER_BOX'
  ruleForm.amount = ''
  ruleForm.rate = ''
  ruleForm.clawbackPolicy = 'PROPORTIONAL'
  ruleForm.effectiveStart = ''
  ruleForm.effectiveEnd = ''
  ruleForm.priority = 0
  ruleForm.status = 'ENABLED'
  ruleForm.remark = ''
  ruleVisible.value = true
}

function showEditRule(row: CommissionRuleVo): void {
  ruleEditing.value = row
  ruleForm.name = row.name
  ruleForm.scope = row.scope
  ruleForm.skuId = row.skuId === null || row.skuId === undefined ? '' : String(row.skuId)
  ruleForm.level = row.level
  ruleForm.ruleType = row.ruleType
  ruleForm.amount = row.amount ?? ''
  ruleForm.rate = row.rate ?? ''
  ruleForm.clawbackPolicy = row.clawbackPolicy ?? 'PROPORTIONAL'
  ruleForm.effectiveStart = row.effectiveStart ?? ''
  ruleForm.effectiveEnd = row.effectiveEnd ?? ''
  ruleForm.priority = row.priority ?? 0
  ruleForm.status = row.status
  ruleForm.remark = row.remark ?? ''
  ruleVisible.value = true
}

async function submitRule(): Promise<void> {
  if (!ruleForm.name.trim()) {
    ElMessage.warning('规则名称必填')
    return
  }
  if (ruleForm.level !== 1 && ruleForm.level !== 2) {
    ElMessage.warning('提成层级仅支持 1 或 2（MAX_COMMISSION_LEVEL=2 硬上限）')
    return
  }
  if (ruleForm.scope === 'SKU') {
    if (!isValidId(ruleForm.skuId)) {
      ElMessage.warning('SKU 范围规则必须填写纯数字 SKU ID')
      return
    }
  }
  const isPercent = ruleForm.ruleType === 'PERCENT_OF_NET_AMOUNT'
  if (isPercent) {
    if (!/^(0(\.\d+)?|1(\.0+)?)$/.test(ruleForm.rate.trim())) {
      ElMessage.warning('比例 rate 须为 0~1 的小数字符串（如 0.0500）')
      return
    }
  } else if (!isValidMoney(ruleForm.amount, false)) {
    ElMessage.warning('固定金额 amount 须为大于 0 且最多两位小数的字符串金额')
    return
  }
  if (ruleForm.effectiveStart && ruleForm.effectiveEnd && ruleForm.effectiveStart > ruleForm.effectiveEnd) {
    ElMessage.warning('生效开始时间不得晚于结束时间')
    return
  }
  const payload: CommissionRulePayload = {
    name: ruleForm.name.trim(),
    scope: ruleForm.scope,
    skuId: ruleForm.scope === 'SKU' ? toPayloadId(ruleForm.skuId) : null,
    level: ruleForm.level,
    ruleType: ruleForm.ruleType,
    amount: isPercent ? null : ruleForm.amount.trim(),
    rate: isPercent ? ruleForm.rate.trim() : null,
    clawbackPolicy: ruleForm.clawbackPolicy,
    effectiveStart: ruleForm.effectiveStart || null,
    effectiveEnd: ruleForm.effectiveEnd || null,
    priority: ruleForm.priority,
    status: ruleForm.status,
    remark: ruleForm.remark.trim() || undefined
  }
  submitting.value = true
  try {
    if (ruleEditing.value) {
      await updateCommissionRule(toPayloadId(ruleEditing.value.id), payload)
      ElMessage.success('推广奖励/业务提成规则已更新')
    } else {
      await createCommissionRule(payload)
      ElMessage.success('推广奖励/业务提成规则已创建')
    }
    ruleVisible.value = false
    await fetchRules()
  } catch {
    // 请求层已提示（含 DIST_422_001 层级超限）
  } finally {
    submitting.value = false
  }
}

async function removeRule(row: CommissionRuleVo): Promise<void> {
  if (!(await confirmAction(`确认删除推广奖励/业务提成规则「${row.name}」？不影响历史流水快照。`, '删除推广奖励/业务提成规则'))) {
    return
  }
  try {
    await deleteCommissionRule(toPayloadId(row.id))
    ElMessage.success('推广奖励/业务提成规则已删除')
    await fetchRules()
  } catch {
    // 请求层已提示
  }
}

// ==================== 系统配置 ====================
const configLoading = ref(false)
const config = ref<DistConfigVo | null>(null)
const configForm = reactive({ maxCommissionLevel: 2, commissionClawbackPolicy: 'PROPORTIONAL' })

async function fetchConfig(): Promise<void> {
  configLoading.value = true
  try {
    const data = await getDistConfig()
    config.value = data
    configForm.maxCommissionLevel = data.maxCommissionLevel
    configForm.commissionClawbackPolicy = data.commissionClawbackPolicy
  } catch {
    // 请求层已提示
  } finally {
    configLoading.value = false
  }
}

async function saveConfig(): Promise<void> {
  if (configForm.maxCommissionLevel !== 1 && configForm.maxCommissionLevel !== 2) {
    ElMessage.warning('最大提成层级 MAX_COMMISSION_LEVEL 仅允许 1 或 2')
    return
  }
  submitting.value = true
  try {
    config.value = await updateDistConfig({
      maxCommissionLevel: configForm.maxCommissionLevel,
      commissionClawbackPolicy: configForm.commissionClawbackPolicy
    })
    ElMessage.success('系统参数已保存')
  } catch {
    // 请求层已提示（422 DIST_422_001）
  } finally {
    submitting.value = false
  }
}

// ==================== 提现审核 ====================
const withdrawLoading = ref(false)
const withdraws = ref<WithdrawVo[]>([])
const withdrawFilters = reactive({ status: '', userId: '' })

async function fetchWithdraws(): Promise<void> {
  withdrawLoading.value = true
  try {
    const query: { status?: string; userId?: string | number } = {}
    if (withdrawFilters.status) query.status = withdrawFilters.status
    if (withdrawFilters.userId.trim() && isValidId(withdrawFilters.userId)) {
      query.userId = toPayloadId(withdrawFilters.userId)
    }
    withdraws.value = await listWithdraws(query)
  } catch {
    // 请求层已提示
  } finally {
    withdrawLoading.value = false
  }
}

const payVisible = ref(false)
const payTarget = ref<WithdrawVo | null>(null)
const payForm = reactive({ payoutVoucherNo: '', receiptUrl: '', remark: '' })

function showPay(row: WithdrawVo): void {
  payTarget.value = row
  payForm.payoutVoucherNo = ''
  payForm.receiptUrl = ''
  payForm.remark = ''
  payVisible.value = true
}

async function submitPay(): Promise<void> {
  if (!payTarget.value) return
  if (!payForm.payoutVoucherNo.trim()) {
    ElMessage.warning('打款凭证号 payoutVoucherNo 必填')
    return
  }
  submitting.value = true
  try {
    await payWithdraw(toPayloadId(payTarget.value.id), {
      payoutVoucherNo: payForm.payoutVoucherNo.trim() || undefined,
      receiptUrl: payForm.receiptUrl.trim() || undefined,
      remark: payForm.remark.trim() || undefined
    })
    ElMessage.success('提现已确认线下打款')
    payVisible.value = false
    await fetchWithdraws()
  } catch {
    // 请求层已提示（含 409 DIST_409_005 负余额/在途退货/锁回拦截）
  } finally {
    submitting.value = false
  }
}

const rejectVisible = ref(false)
const rejectTarget = ref<WithdrawVo | null>(null)
const rejectReason = ref('')

function showReject(row: WithdrawVo): void {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitReject(): Promise<void> {
  if (!rejectTarget.value) return
  if (!rejectReason.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  submitting.value = true
  try {
    await rejectWithdraw(toPayloadId(rejectTarget.value.id), rejectReason.value.trim())
    ElMessage.success('提现申请已驳回并解冻金额')
    rejectVisible.value = false
    await fetchWithdraws()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

function handleTabChange(): void {
  if (activeTab.value === 'relations') void fetchRelations()
  else if (activeTab.value === 'rules') void fetchRules()
  else if (activeTab.value === 'config') void fetchConfig()
  else if (activeTab.value === 'withdraws') void fetchWithdraws()
}

onMounted(() => {
  handleTabChange()
})

async function refreshCurrent(): Promise<void> {
  handleTabChange()
}
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">分销与提现（推广奖励 / 业务提成）</h2>
        <p class="page-subtitle">组织关系树、推广奖励/业务提成规则、系统参数与提现打款审核（全部对接 /api/v1/admin/dist，不包含提成流水查询接口）</p>
      </div>
      <el-button :icon="Refresh" @click="refreshCurrent">刷新当前列表</el-button>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane v-if="canOrg" label="组织关系" name="relations">
        <div class="table-page__toolbar">
          <div class="muted">按父子关系展示层级树；迁移时后端校验防环（409 DIST_409_001）与路径长度（≤2048，422 DIST_422_003）。</div>
          <div class="toolbar-actions">
            <el-button :icon="Refresh" :loading="relationLoading" @click="fetchRelations">刷新</el-button>
            <el-button type="primary" @click="showCreateRelation">新建节点</el-button>
          </div>
        </div>
        <el-table
          v-loading="relationLoading"
          :data="relationTree"
          row-key="id"
          border
          default-expand-all
          :tree-props="{ children: 'children' }"
          empty-text="暂无组织关系节点"
        >
          <el-table-column label="节点 ID" width="150">
            <template #default="{ row }"><span class="num">{{ idText(row.id) }}</span></template>
          </el-table-column>
          <el-table-column label="用户 ID" width="150">
            <template #default="{ row }"><span class="num">{{ idText(row.userId) }}</span></template>
          </el-table-column>
          <el-table-column label="层级" width="80" align="center">
            <template #default="{ row }">L{{ row.depth }}</template>
          </el-table-column>
          <el-table-column prop="ancestorPath" label="祖先路径" min-width="200" />
          <el-table-column prop="nodeType" label="节点类型" width="110" align="center" />
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button text type="primary" @click="showReparent(row)">迁移</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane v-if="canOrg" label="推广奖励/业务提成" name="rules">
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          class="notice"
          title="最大提成层级硬上限 MAX_COMMISSION_LEVEL=2：推广奖励/业务提成仅支持 1 级 / 2 级；超出将由后端返回 422 DIST_422_001。"
        />
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">层级</span>
            <el-select v-model="ruleFilters.level" clearable placeholder="全部">
              <el-option label="1 级" :value="1" />
              <el-option label="2 级" :value="2" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">SKU ID</span>
            <el-input v-model="ruleFilters.skuId" clearable @keyup.enter="fetchRules" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="ruleFilters.status" clearable placeholder="全部">
              <el-option label="启用 ENABLED" value="ENABLED" />
              <el-option label="停用 DISABLED" value="DISABLED" />
            </el-select>
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchRules">查询</el-button>
            <el-button @click="ruleFilters.level = ''; ruleFilters.skuId = ''; ruleFilters.status = ''; fetchRules()">重置</el-button>
            <el-button type="primary" plain @click="showCreateRule">新增规则</el-button>
          </div>
        </div>
        <el-table v-loading="ruleLoading" :data="rules" border stripe row-key="id" empty-text="暂无推广奖励/业务提成规则">
          <el-table-column prop="name" label="规则名称" min-width="150" />
          <el-table-column label="层级 / 范围" width="140">
            <template #default="{ row }">
              <div>L{{ row.level }} · {{ row.scope }}</div>
              <div class="muted">{{ row.skuId !== null && row.skuId !== undefined ? 'SKU ' + idText(row.skuId) : '全局' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="计提方式" width="140">
            <template #default="{ row }">
              <div>{{ RULE_TYPE_LABELS[row.ruleType] ?? row.ruleType }}</div>
              <div class="muted num">{{ row.ruleType === 'PERCENT_OF_NET_AMOUNT' ? text(row.rate) : money(row.amount) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="扣回策略" width="120" align="center">
            <template #default="{ row }"><StatusBadge :status="row.clawbackPolicy" /></template>
          </el-table-column>
          <el-table-column label="生效时间窗" min-width="200">
            <template #default="{ row }">
              <div class="muted">{{ text(row.effectiveStart) }} ~ {{ text(row.effectiveEnd) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="priority" label="优先级" width="80" align="center" />
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="操作" width="130" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button text type="primary" @click="showEditRule(row)">编辑</el-button>
              <el-button text type="danger" @click="removeRule(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane v-if="canConfig" label="系统参数" name="config">
        <div v-loading="configLoading" class="config-box">
          <el-alert type="warning" :closable="false" show-icon class="notice" title="MAX_COMMISSION_LEVEL（最大提成层级）硬上限为 2（仅可选 1/2）；commission_clawback_policy 默认 PROPORTIONAL，历史流水快照不受修改影响。" />
          <el-form label-width="190px" style="max-width: 560px">
            <el-form-item label="最大提成层级">
              <el-radio-group v-model="configForm.maxCommissionLevel">
                <el-radio :value="1">1 级</el-radio>
                <el-radio :value="2">2 级（MAX_COMMISSION_LEVEL=2 上限）</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="提成默认退货扣回策略">
              <el-radio-group v-model="configForm.commissionClawbackPolicy">
                <el-radio value="PROPORTIONAL">PROPORTIONAL（按退货比例扣回）</el-radio>
                <el-radio value="FULL_ORDER">FULL_ORDER（整单全扣）</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="当前生效配置">
              <span v-if="config" class="muted">
                MAX_COMMISSION_LEVEL={{ config.maxCommissionLevel }}，策略 {{ config.commissionClawbackPolicy }}
              </span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="submitting" @click="saveConfig">保存配置</el-button>
            </el-form-item>
          </el-form>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="canWithdraw" label="提现审核" name="withdraws">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="notice"
          title="打款审批风控：账户可用余额为负、存在在途退货或未完结提成锁回时后端返回 409 DIST_409_005 拦截，需先处理退货冲销。"
        />
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="withdrawFilters.status" clearable placeholder="全部">
              <el-option label="待审核 PENDING_REVIEW" value="PENDING_REVIEW" />
              <el-option label="已审待打款 APPROVED" value="APPROVED" />
              <el-option label="已打款 PAID" value="PAID" />
              <el-option label="已驳回 REJECTED" value="REJECTED" />
              <el-option label="已撤回 CANCELLED" value="CANCELLED" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">用户 ID</span>
            <el-input v-model="withdrawFilters.userId" clearable @keyup.enter="fetchWithdraws" />
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchWithdraws">查询</el-button>
            <el-button @click="withdrawFilters.status = ''; withdrawFilters.userId = ''; fetchWithdraws()">重置</el-button>
          </div>
        </div>
        <el-table v-loading="withdrawLoading" :data="withdraws" border stripe row-key="id" empty-text="暂无提现申请">
          <el-table-column prop="withdrawNo" label="提现单号" min-width="170" />
          <el-table-column label="用户" width="120">
            <template #default="{ row }">{{ idText(row.userId) }}</template>
          </el-table-column>
          <el-table-column label="提现金额" width="120" align="right" class-name="col-money">
            <template #default="{ row }"><span class="amount-strong">{{ money(row.amount) }}</span></template>
          </el-table-column>
          <el-table-column label="收款账户" min-width="200">
            <template #default="{ row }">
              <div>{{ text(row.bankAccountName) }}</div>
              <div class="muted">{{ text(row.bankName) }} · {{ text(row.bankCardNoMask) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="130" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="审核 / 打款信息" min-width="200">
            <template #default="{ row }">
              <div class="muted">审核：{{ idText(row.reviewBy) }} {{ text(row.reviewTime) }} {{ text(row.reviewRemark) }}</div>
              <div class="muted">打款：{{ idText(row.paidBy) }} {{ text(row.paidTime) }} {{ text(row.payoutVoucherNo) }}</div>
              <SecureFileLink
                v-if="row.receiptUrl"
                :source="row.receiptUrl"
                title="打款回单"
                label="查看打款回单"
              />
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="申请时间" width="170" />
          <el-table-column label="操作" width="150" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING_REVIEW'">
                <el-button text type="success" @click="showPay(row)">确认打款</el-button>
                <el-button text type="danger" @click="showReject(row)">驳回</el-button>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 新建组织节点 -->
    <el-dialog v-model="createRelVisible" title="新建组织关系节点" width="500px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="用户 ID" required>
          <el-input v-model="createRelForm.userId" maxlength="32" placeholder="纯数字用户 ID" />
        </el-form-item>
        <el-form-item label="父节点 ID">
          <el-input v-model="createRelForm.parentId" maxlength="32" placeholder="留空创建根节点；否则填组织关系节点 ID" />
        </el-form-item>
        <el-form-item label="节点类型">
          <el-select v-model="createRelForm.nodeType" style="width: 100%">
            <el-option label="USER" value="USER" />
            <el-option label="PROMOTER" value="PROMOTER" />
            <el-option label="STORE" value="STORE" />
            <el-option label="INTERNAL" value="INTERNAL" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createRelVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCreateRelation">创建</el-button>
      </template>
    </el-dialog>

    <!-- 迁移节点 -->
    <el-dialog v-model="reparentVisible" title="迁移组织节点（子树随迁）" width="520px" destroy-on-close>
      <el-alert title="迁移会整体移动该节点及其所有后代；新父节点不能是自身或其后代（防环校验失败返回 409 DIST_409_001）。留空表示迁为根节点。" type="warning" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="100px">
        <el-form-item label="当前节点">
          <span>节点 {{ idText(reparentTarget?.id) }}（用户 {{ idText(reparentTarget?.userId) }}，当前 L{{ reparentTarget?.depth }}）</span>
        </el-form-item>
        <el-form-item label="新父节点 ID">
          <el-input v-model="reparentForm.newParentId" maxlength="32" placeholder="留空 = 迁为根节点" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reparentVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitReparent">确认迁移</el-button>
      </template>
    </el-dialog>

    <!-- 推广奖励 / 业务提成规则弹窗 -->
    <el-dialog v-model="ruleVisible" :title="ruleEditing ? '编辑推广奖励/业务提成规则' : '新增推广奖励/业务提成规则'" width="680px" destroy-on-close>
      <el-form label-width="110px">
        <div class="form-grid">
          <el-form-item label="规则名称" required>
            <el-input v-model="ruleForm.name" maxlength="128" />
          </el-form-item>
          <el-form-item label="适用层级" required>
            <el-select v-model="ruleForm.level" style="width: 100%">
              <el-option label="1 级（L1）" :value="1" />
              <el-option label="2 级（L2，硬上限）" :value="2" />
            </el-select>
          </el-form-item>
          <el-form-item label="范围">
            <el-select v-model="ruleForm.scope" style="width: 100%">
              <el-option label="全局 GLOBAL" value="GLOBAL" />
              <el-option label="指定 SKU" value="SKU" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="ruleForm.scope === 'SKU'" label="SKU ID" required>
            <el-input v-model="ruleForm.skuId" maxlength="32" placeholder="纯数字 SKU ID" />
          </el-form-item>
          <el-form-item label="计提方式" required>
            <el-select v-model="ruleForm.ruleType" style="width: 100%">
              <el-option label="按箱固定 FIXED_PER_BOX" value="FIXED_PER_BOX" />
              <el-option label="按单固定 FIXED_PER_ORDER" value="FIXED_PER_ORDER" />
              <el-option label="净额比例 PERCENT_OF_NET_AMOUNT" value="PERCENT_OF_NET_AMOUNT" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="ruleForm.ruleType !== 'PERCENT_OF_NET_AMOUNT'" label="固定金额" required>
            <el-input v-model="ruleForm.amount" maxlength="20" placeholder="字符串金额，如 2.00" />
          </el-form-item>
          <el-form-item v-else label="比例 rate" required>
            <el-input v-model="ruleForm.rate" maxlength="20" placeholder="0~1 小数，如 0.0500" />
          </el-form-item>
          <el-form-item label="扣回策略">
            <el-select v-model="ruleForm.clawbackPolicy" style="width: 100%">
              <el-option label="按比例扣回 PROPORTIONAL" value="PROPORTIONAL" />
              <el-option label="整单全扣 FULL_ORDER" value="FULL_ORDER" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="ruleForm.status" style="width: 100%">
              <el-option label="启用 ENABLED" value="ENABLED" />
              <el-option label="停用 DISABLED" value="DISABLED" />
            </el-select>
          </el-form-item>
          <el-form-item label="生效开始">
            <el-date-picker v-model="ruleForm.effectiveStart" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
          </el-form-item>
          <el-form-item label="生效结束">
            <el-date-picker v-model="ruleForm.effectiveEnd" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
          </el-form-item>
          <el-form-item label="优先级">
            <el-input-number v-model="ruleForm.priority" :min="0" :max="99999" />
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="ruleForm.remark" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitRule">保存</el-button>
      </template>
    </el-dialog>

    <!-- 确认打款 -->
    <el-dialog v-model="payVisible" title="确认线下打款" width="540px" destroy-on-close>
      <el-alert title="打款凭证号必填（回单图 URL 可选）；若账户余额为负或存在在途退货/未完结锁回，后端将返回 409 DIST_409_005 拦截。" type="warning" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="110px">
        <el-form-item label="提现单">
          <span>{{ payTarget?.withdrawNo }}，金额 {{ money(payTarget?.amount) }}</span>
        </el-form-item>
        <el-form-item label="打款凭证号" required>
          <el-input v-model="payForm.payoutVoucherNo" maxlength="64" placeholder="银行流水号/回单编号" />
        </el-form-item>
        <el-form-item label="回单图 URL / key">
          <el-input v-model="payForm.receiptUrl" maxlength="255" placeholder="https://... 或对象 key（如 payment/xxx.jpg）" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="payForm.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitPay">确认打款</el-button>
      </template>
    </el-dialog>

    <!-- 驳回提现 -->
    <el-dialog v-model="rejectVisible" title="驳回提现申请" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="提现单"><span>{{ rejectTarget?.withdrawNo }}</span></el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectReason" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.notice {
  margin-bottom: 12px;
}

.filter-bar {
  margin-bottom: 12px;
}

.filter-bar .filter-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.filter-bar .filter-item__label {
  font-size: var(--fs-13);
  color: var(--text-3);
  white-space: nowrap;
}

.toolbar-actions {
  display: flex;
  gap: 8px;
}

.config-box {
  min-height: 200px;
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
