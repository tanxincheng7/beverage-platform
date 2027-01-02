<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import {
  createInvoiceTitle,
  deleteInvoiceTitle,
  listInvoiceRequests,
  listInvoiceTitles,
  updateInvoiceTitle
} from '@/api/invoice'
import type { InvoiceRequestVo, InvoiceTitleRequest, InvoiceTitleVo } from '@/types/invoice'
import { useAuthStore } from '@/stores/auth'
import { ERROR_CODE } from '@/constants/enums'
import { INVOICE_STATUS, INVOICE_TITLE_TYPE, INVOICE_TYPE } from '@/constants/enums'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isOwner = computed(() => auth.isOwner && Boolean(auth.storeContext))

const loading = ref(true)
const loadError = ref('')
const activeTab = ref<'requests' | 'titles'>('requests')
const requests = ref<InvoiceRequestVo[]>([])
const titles = ref<InvoiceTitleVo[]>([])
const actingId = ref('')

// ---------- 抬头表单弹窗 ----------
const titleVisible = ref(false)
const editingTitleId = ref('')
const titleSubmitting = ref(false)
const titleError = ref('')
const titleForm = reactive({
  titleType: INVOICE_TITLE_TYPE.ENTERPRISE as 'ENTERPRISE' | 'PERSONAL',
  titleName: '',
  taxNo: '',
  bankName: '',
  bankAccount: '',
  address: '',
  phone: '',
  email: '',
  isDefault: false
})

function invoiceTypeLabel(type: string): string {
  if (type === INVOICE_TYPE.SPECIAL) return '增值税专用发票'
  if (type === INVOICE_TYPE.NORMAL) return '电子普通发票'
  return type
}

function titleTypeLabel(type: string): string {
  if (type === INVOICE_TITLE_TYPE.ENTERPRISE) return '企业'
  if (type === INVOICE_TITLE_TYPE.PERSONAL) return '个人'
  return type
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    if (!auth.storeContext) {
      await auth.bootstrap().catch(() => undefined)
    }
    if (!isOwner.value) {
      loading.value = false
      return
    }
    const [reqRes, titleRes] = await Promise.all([listInvoiceRequests(), listInvoiceTitles()])
    requests.value = reqRes
    titles.value = titleRes
  } catch (err) {
    loadError.value = err instanceof Error ? err.message : '加载发票数据失败'
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void load()
})

function handlePrivacyAccepted(): void {
  void load()
}

function goCreateRequest(): void {
  uni.navigateTo({ url: '/subpkg-biz/invoice-create' })
}

function goRequestDetail(item: InvoiceRequestVo): void {
  uni.navigateTo({ url: `/subpkg-biz/invoice-detail?id=${encodeURIComponent(String(item.id))}` })
}

function resetTitleForm(): void {
  editingTitleId.value = ''
  titleError.value = ''
  titleForm.titleType = INVOICE_TITLE_TYPE.ENTERPRISE
  titleForm.titleName = ''
  titleForm.taxNo = ''
  titleForm.bankName = ''
  titleForm.bankAccount = ''
  titleForm.address = ''
  titleForm.phone = ''
  titleForm.email = ''
  titleForm.isDefault = false
}

function openCreateTitle(): void {
  resetTitleForm()
  const hasDefault = titles.value.some((t) => t.isDefault === 1)
  titleForm.isDefault = !hasDefault
  titleVisible.value = true
}

function openEditTitle(title: InvoiceTitleVo): void {
  editingTitleId.value = String(title.id)
  titleError.value = ''
  titleForm.titleType = title.titleType === INVOICE_TITLE_TYPE.PERSONAL ? 'PERSONAL' : 'ENTERPRISE'
  titleForm.titleName = title.titleName
  titleForm.taxNo = title.taxNo ?? ''
  titleForm.bankName = title.bankName ?? ''
  titleForm.bankAccount = title.bankAccount ?? ''
  titleForm.address = title.address ?? ''
  titleForm.phone = title.phone ?? ''
  titleForm.email = title.email ?? ''
  titleForm.isDefault = title.isDefault === 1
  titleVisible.value = true
}

function closeTitleDialog(): void {
  if (titleSubmitting.value) return
  titleVisible.value = false
}

function selectTitleType(type: 'ENTERPRISE' | 'PERSONAL'): void {
  titleForm.titleType = type
  if (type === INVOICE_TITLE_TYPE.PERSONAL) {
    titleForm.taxNo = ''
    titleForm.bankName = ''
    titleForm.bankAccount = ''
  }
}

function validateTitleForm(): string | null {
  const name = titleForm.titleName.trim()
  if (!name) return '请输入发票抬头名称'
  if (titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE) {
    const taxNo = titleForm.taxNo.trim()
    if (!taxNo) return '企业抬头税号必填'
    if (!/^[0-9A-Za-z]{15,20}$/.test(taxNo)) return '企业抬头税号需为 15~20 位字母数字'
    if (!titleForm.bankName.trim()) return '企业抬头开户行必填'
    if (!titleForm.bankAccount.trim()) return '企业抬头开户账号必填'
  }
  return null
}

async function submitTitle(): Promise<void> {
  if (titleSubmitting.value) return
  const err = validateTitleForm()
  if (err) {
    titleError.value = err
    return
  }
  titleError.value = ''
  const payload: InvoiceTitleRequest = {
    titleType: titleForm.titleType,
    titleName: titleForm.titleName.trim(),
    taxNo: titleForm.taxNo.trim() || undefined,
    bankName: titleForm.bankName.trim() || undefined,
    bankAccount: titleForm.bankAccount.trim() || undefined,
    address: titleForm.address.trim() || undefined,
    phone: titleForm.phone.trim() || undefined,
    email: titleForm.email.trim() || undefined,
    isDefault: titleForm.isDefault ? 1 : 0
  }
  titleSubmitting.value = true
  try {
    if (editingTitleId.value) {
      await updateInvoiceTitle(editingTitleId.value, payload)
      uni.showToast({ title: '发票抬头已更新', icon: 'none' })
    } else {
      await createInvoiceTitle(payload)
      uni.showToast({ title: '发票抬头已新增', icon: 'none' })
    }
    titleVisible.value = false
    await load()
  } catch (e) {
    const apiErr = e as ApiError
    titleError.value = apiErr?.message || '保存发票抬头失败'
  } finally {
    titleSubmitting.value = false
  }
}

function handleDeleteTitle(title: InvoiceTitleVo): void {
  if (actingId.value) return
  uni.showModal({
    title: '删除发票抬头',
    content: `确认删除「${title.titleName}」？如该抬头存在开票中申请将无法删除。`,
    confirmText: '确认删除',
    success: (res) => {
      if (!res.confirm) return
      void (async () => {
        actingId.value = String(title.id)
        try {
          await deleteInvoiceTitle(title.id)
          uni.showToast({ title: '已删除发票抬头', icon: 'none' })
          await load()
        } catch (e) {
          const apiErr = e as ApiError
          if (apiErr?.code === ERROR_CODE.INVOICE_STATUS_INVALID || apiErr?.status === 409) {
            uni.showToast({ title: apiErr.message || '抬头被开票中申请引用，暂不可删除', icon: 'none', duration: 3000 })
          } else if (apiErr?.message) {
            uni.showToast({ title: apiErr.message, icon: 'none', duration: 3000 })
          }
        } finally {
          actingId.value = ''
        }
      })()
    }
  })
}
</script>

<template>
  <view class="page invoice-page">
    <view v-if="!loading && !isOwner" class="card owner-only">
      <view class="owner-only__title">仅门店主账号（OWNER）可管理开票抬头与申请</view>
      <view class="muted">当前账号为门店店员（STAFF）或未关联门店，请联系店主办理开票。</view>
    </view>

    <template v-else>
      <scroll-view scroll-x class="invoice-tabs" :show-scrollbar="false">
        <view class="invoice-tabs__inner">
          <view
            class="invoice-tab"
            :class="{ 'is-active': activeTab === 'requests' }"
            @tap="activeTab = 'requests'"
          >
            <text>开票申请</text>
          </view>
          <view
            class="invoice-tab"
            :class="{ 'is-active': activeTab === 'titles' }"
            @tap="activeTab = 'titles'"
          >
            <text>发票抬头（{{ titles.length }}）</text>
          </view>
        </view>
      </scroll-view>

      <view v-if="loading" class="invoice-body">
        <view v-for="n in 3" :key="n" class="skeleton invoice-skeleton" />
      </view>

      <view v-else-if="loadError" class="empty-state">
        <view class="empty-state__icon">!</view>
        <view class="muted">{{ loadError }}</view>
        <view class="btn-ghost invoice-empty-btn" @tap="load">
          <text>重新加载</text>
        </view>
      </view>

      <!-- 开票申请 Tab -->
      <view v-else-if="activeTab === 'requests'" class="invoice-body">
        <view class="invoice-toolbar">
          <text class="muted">选择合规订单提交开票申请，发票金额以后端重算为准</text>
          <view class="btn-primary invoice-toolbar__btn" @tap="goCreateRequest">
            <text>申请开票</text>
          </view>
        </view>

        <view v-if="requests.length === 0" class="empty-state">
          <view class="empty-state__icon">票</view>
          <view class="muted">暂无开票申请</view>
        </view>

        <view v-else>
          <view
            v-for="item in requests"
            :key="String(item.id)"
            class="card invoice-card"
            @tap="goRequestDetail(item)"
          >
            <view class="invoice-card__head">
              <text class="invoice-card__no num ellipsis">申请单 {{ item.requestNo }}</text>
              <StatusBadge :status="item.status" :label="statusLabel(item.status)" />
            </view>
            <view class="invoice-card__title ellipsis">
              {{ item.titleSnapshot?.titleName || `抬头 #${item.titleId}` }}
              <text v-if="item.status === INVOICE_STATUS.RED_FLUSHED" class="badge-scrap invoice-card__red">已红冲</text>
            </view>
            <view class="invoice-card__meta">
              <text>{{ invoiceTypeLabel(item.invoiceType) }}</text>
              <text>·</text>
              <text>{{ item.orderIds.length }} 笔订单</text>
              <text>·</text>
              <text>{{ item.createTime || '—' }}</text>
            </view>
            <view class="invoice-card__foot">
              <view>
                <text class="invoice-card__label">开票金额</text>
                <text class="invoice-card__amount num">¥{{ item.totalAmount }}</text>
              </view>
              <text class="invoice-card__link">查看详情 ›</text>
            </view>
          </view>
        </view>
      </view>

      <!-- 发票抬头 Tab -->
      <view v-else class="invoice-body">
        <view class="invoice-toolbar">
          <text class="muted">共 {{ titles.length }} 个抬头；企业抬头需填写税号与开户行信息</text>
          <view class="btn-primary invoice-toolbar__btn" @tap="openCreateTitle">
            <text>新增抬头</text>
          </view>
        </view>

        <view v-if="titles.length === 0" class="empty-state">
          <view class="empty-state__icon">抬</view>
          <view class="muted">暂无发票抬头，请先新增</view>
        </view>

        <view v-else>
          <view v-for="title in titles" :key="String(title.id)" class="card title-card">
            <view class="title-card__head">
              <text class="title-card__name ellipsis">{{ title.titleName }}</text>
              <text v-if="title.isDefault === 1" class="title-card__default">默认</text>
              <text class="title-card__type">{{ titleTypeLabel(title.titleType) }}</text>
            </view>
            <view class="title-card__row">
              <text class="title-card__label">税号</text>
              <text class="title-card__value num">{{ title.taxNo || '—' }}</text>
            </view>
            <view class="title-card__row">
              <text class="title-card__label">开户行</text>
              <text class="title-card__value">{{ title.bankName || '—' }}</text>
            </view>
            <view class="title-card__row">
              <text class="title-card__label">账号</text>
              <text class="title-card__value num">{{ title.bankAccount || '—' }}</text>
            </view>
            <view v-if="title.address || title.phone" class="title-card__row">
              <text class="title-card__label">地址电话</text>
              <text class="title-card__value">{{ title.address || '—' }} {{ title.phone || '' }}</text>
            </view>
            <view class="title-card__actions">
              <view class="title-card__action" @tap="openEditTitle(title)">
                <text>编辑</text>
              </view>
              <view
                class="title-card__action title-card__action--danger"
                :class="{ 'is-disabled': actingId === String(title.id) }"
                @tap="handleDeleteTitle(title)"
              >
                <text>{{ actingId === String(title.id) ? '删除中…' : '删除' }}</text>
              </view>
            </view>
          </view>
        </view>
      </view>
    </template>

    <!-- 抬头新增/编辑弹窗 -->
    <view v-if="titleVisible" class="title-mask" @touchmove.stop.prevent>
      <view class="title-dialog">
        <view class="title-dialog__title">{{ editingTitleId ? '编辑发票抬头' : '新增发票抬头' }}</view>
        <scroll-view scroll-y class="title-dialog__body">
          <view class="title-dialog__types">
            <view
              class="title-dialog__type"
              :class="{ 'is-active': titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE }"
              @tap="selectTitleType(INVOICE_TITLE_TYPE.ENTERPRISE)"
            >
              <text>企业抬头</text>
            </view>
            <view
              class="title-dialog__type"
              :class="{ 'is-active': titleForm.titleType === INVOICE_TITLE_TYPE.PERSONAL }"
              @tap="selectTitleType(INVOICE_TITLE_TYPE.PERSONAL)"
            >
              <text>个人抬头</text>
            </view>
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">抬头名称 <text class="title-dialog__required">*</text></text>
            <input
              v-model="titleForm.titleName"
              class="title-dialog__input"
              maxlength="128"
              placeholder="请输入发票抬头名称"
            />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">
              税号{{ titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE ? ' ' : '（可选）' }}
              <text v-if="titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE" class="title-dialog__required">*</text>
            </text>
            <input
              v-model="titleForm.taxNo"
              class="title-dialog__input"
              maxlength="20"
              placeholder="15~20 位字母数字"
            />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">
              开户行{{ titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE ? ' ' : '（可选）' }}
              <text v-if="titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE" class="title-dialog__required">*</text>
            </text>
            <input
              v-model="titleForm.bankName"
              class="title-dialog__input"
              maxlength="64"
              placeholder="开户银行名称"
            />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">
              开户账号{{ titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE ? ' ' : '（可选）' }}
              <text v-if="titleForm.titleType === INVOICE_TITLE_TYPE.ENTERPRISE" class="title-dialog__required">*</text>
            </text>
            <input
              v-model="titleForm.bankAccount"
              class="title-dialog__input"
              maxlength="64"
              placeholder="对公银行账号"
            />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">地址（专票必填）</text>
            <input v-model="titleForm.address" class="title-dialog__input" maxlength="255" placeholder="企业注册地址" />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">电话（专票必填）</text>
            <input v-model="titleForm.phone" class="title-dialog__input" maxlength="32" placeholder="企业联系电话" />
          </view>
          <view class="title-dialog__field">
            <text class="title-dialog__label">电子邮箱（可选）</text>
            <input v-model="titleForm.email" class="title-dialog__input" maxlength="128" placeholder="接收电子发票邮箱" />
          </view>
          <view class="title-dialog__default" @tap="titleForm.isDefault = !titleForm.isDefault">
            <view class="title-dialog__check" :class="{ 'is-checked': titleForm.isDefault }">
              <text v-if="titleForm.isDefault">✓</text>
            </view>
            <text>设为默认抬头</text>
          </view>
          <view v-if="titleError" class="title-dialog__error">{{ titleError }}</view>
        </scroll-view>
        <view class="title-dialog__actions">
          <view class="title-dialog__btn title-dialog__btn--ghost" @tap="closeTitleDialog">
            <text>取消</text>
          </view>
          <view
            class="title-dialog__btn title-dialog__btn--primary"
            :class="{ 'is-disabled': titleSubmitting }"
            @tap="submitTitle"
          >
            <text>{{ titleSubmitting ? '保存中…' : '保存' }}</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.invoice-page {
  padding-bottom: 48rpx;
}

.owner-only {
  margin: 48rpx $page-pad 0;
  padding: 40rpx 28rpx;
  text-align: center;
}

.owner-only__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.invoice-tabs {
  background: $bg-surface;
  border-bottom: 2rpx solid $border-subtle;
  white-space: nowrap;
}

.invoice-tabs__inner {
  display: inline-flex;
  padding: 0 16rpx;
}

.invoice-tab {
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  font-size: $fs-base;
  color: $text-3;
  position: relative;
}

.invoice-tab.is-active {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.invoice-tab.is-active::after {
  content: '';
  position: absolute;
  left: 24rpx;
  right: 24rpx;
  bottom: 8rpx;
  height: 6rpx;
  border-radius: $r-full;
  background: $brand-600;
}

.invoice-body {
  padding: 20rpx $page-pad 0;
}

.invoice-skeleton {
  height: 200rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.invoice-empty-btn {
  margin-top: 24rpx;
}

.invoice-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  margin-bottom: 16rpx;
}

.invoice-toolbar__btn {
  flex-shrink: 0;
  min-height: $hit-min;
  height: $hit-min;
  padding: 0 28rpx;
  font-size: $fs-sm;
}

.invoice-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.invoice-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.invoice-card__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-3;
}

.invoice-card__title {
  margin-top: 12rpx;
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.invoice-card__red {
  margin-left: 8rpx;
}

.invoice-card__meta {
  margin-top: 8rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.invoice-card__foot {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.invoice-card__label {
  font-size: $fs-aux;
  color: $text-4;
  margin-right: 8rpx;
}

.invoice-card__amount {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.invoice-card__link {
  font-size: $fs-sm;
  color: $brand-600;
}

.title-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.title-card__head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10rpx;
  margin-bottom: 10rpx;
}

.title-card__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
  max-width: 100%;
}

.title-card__default {
  @include badge($brand-50, $brand-700, $brand-200);
}

.title-card__type {
  @include badge($gray-50, $text-3, $border-subtle);
}

.title-card__row {
  display: flex;
  align-items: flex-start;
  gap: 16rpx;
  padding: 8rpx 0;
  font-size: $fs-sm;
}

.title-card__label {
  width: 140rpx;
  flex-shrink: 0;
  color: $text-4;
}

.title-card__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.title-card__actions {
  margin-top: 12rpx;
  padding-top: 12rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  justify-content: flex-end;
  gap: 16rpx;
}

.title-card__action {
  min-height: $hit-min;
  padding: 0 28rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  font-size: $fs-sm;
  color: $text-2;
}

.title-card__action--danger {
  border-color: $danger-200;
  background: $danger-50;
  color: $danger-700;
}

.title-card__action.is-disabled {
  opacity: 0.6;
}

.title-mask {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 600;
  background: rgba(14, 20, 28, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 32rpx;
}

.title-dialog {
  width: 100%;
  max-height: 88vh;
  background: $bg-surface;
  border-radius: $r-lg;
  padding: 28rpx 24rpx;
  display: flex;
  flex-direction: column;
  box-shadow: $shadow-lg;
}

.title-dialog__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  text-align: center;
}

.title-dialog__body {
  max-height: 62vh;
  margin-top: 16rpx;
}

.title-dialog__types {
  display: flex;
  gap: 16rpx;
  margin-bottom: 16rpx;
}

.title-dialog__type {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  color: $text-3;
}

.title-dialog__type.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.title-dialog__field {
  margin-bottom: 16rpx;
}

.title-dialog__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.title-dialog__required {
  color: $danger-500;
}

.title-dialog__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.title-dialog__default {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: $hit-min;
  font-size: $fs-base;
  color: $text-2;
}

.title-dialog__check {
  width: 40rpx;
  height: 40rpx;
  border-radius: $r-xs;
  border: 2rpx solid $border-strong;
  background: $bg-surface;
  display: flex;
  align-items: center;
  justify-content: center;
  color: $gray-0;
  font-size: 28rpx;
}

.title-dialog__check.is-checked {
  background: $brand-600;
  border-color: $brand-600;
}

.title-dialog__error {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.title-dialog__actions {
  margin-top: 20rpx;
  display: flex;
  gap: 16rpx;
}

.title-dialog__btn {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.title-dialog__btn--ghost {
  background: $gray-100;
  color: $text-2;
}

.title-dialog__btn--primary {
  background: $brand-600;
  color: $gray-0;
}

.title-dialog__btn.is-disabled {
  opacity: 0.6;
}
</style>
