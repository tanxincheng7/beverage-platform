<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { createStoreMember, listStoreMembers, updateStoreMember } from '@/api/customer'
import type { MemberVo } from '@/types/auth'
import { useAuthStore } from '@/stores/auth'
import { MEMBER_ROLE, MEMBER_STATUS, STAFF_PERMISSION } from '@/constants/enums'
import { permissionLabel, statusLabel } from '@/utils/labels'
import { maskPhone } from '@/utils/money'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()

const isOwner = computed(() => auth.isOwner && Boolean(auth.storeContext))
const storeId = computed(() => auth.storeContext?.currentStoreId ?? '')

const loading = ref(true)
const members = ref<MemberVo[]>([])
const loadError = ref('')
const form = reactive({
  phone: '',
  permissions: [STAFF_PERMISSION.ORDER_VIEW, STAFF_PERMISSION.ORDER_PLACE] as string[]
})
const submitting = ref(false)
const togglingId = ref('')

const PERMISSION_OPTIONS: Array<{ value: string; label: string }> = [
  { value: STAFF_PERMISSION.ORDER_VIEW, label: '查看订单' },
  { value: STAFF_PERMISSION.ORDER_PLACE, label: '下单' }
]

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    if (!auth.storeContext) {
      await auth.bootstrap().catch(() => undefined)
    }
    if (!isOwner.value) {
      members.value = []
      return
    }
    members.value = await listStoreMembers(auth.storeContext!.currentStoreId, true)
  } catch (err) {
    loadError.value = err instanceof Error ? err.message : '加载子账号失败'
    members.value = []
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

function togglePermission(value: string): void {
  const idx = form.permissions.indexOf(value)
  if (idx >= 0) {
    form.permissions.splice(idx, 1)
  } else {
    form.permissions.push(value)
  }
}

async function handleAdd(): Promise<void> {
  if (submitting.value) return
  if (!isOwner.value || !storeId.value) {
    uni.showToast({ title: '仅门店主账号（OWNER）可管理子账号', icon: 'none' })
    return
  }
  const phone = form.phone.trim()
  if (!/^1\d{10}$/.test(phone)) {
    uni.showToast({ title: '请输入 11 位手机号', icon: 'none' })
    return
  }
  if (form.permissions.length === 0) {
    uni.showToast({ title: '请至少选择一个子账号权限', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    await createStoreMember(
      storeId.value,
      { phone, permissions: [...form.permissions] },
      true
    )
    form.phone = ''
    uni.showToast({ title: '已添加门店子账号', icon: 'none' })
    await load()
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '添加子账号失败', icon: 'none', duration: 3000 })
  } finally {
    submitting.value = false
  }
}

function handleToggle(member: MemberVo): void {
  if (member.memberRole === MEMBER_ROLE.OWNER) return
  const disabling = member.status === MEMBER_STATUS.ENABLED
  const doToggle = async (): Promise<void> => {
    if (togglingId.value) return
    togglingId.value = String(member.id)
    try {
      await updateStoreMember(
        storeId.value,
        member.id,
        { status: disabling ? MEMBER_STATUS.DISABLED : MEMBER_STATUS.ENABLED },
        true
      )
      uni.showToast({ title: disabling ? '已禁用子账号' : '已启用子账号', icon: 'none' })
      await load()
    } catch (err) {
      const apiErr = err as ApiError
      uni.showToast({ title: apiErr?.message || '操作失败', icon: 'none', duration: 3000 })
    } finally {
      togglingId.value = ''
    }
  }
  if (disabling) {
    uni.showModal({
      title: '禁用子账号',
      content: `确认禁用 ${member.nickname || maskPhone(member.phone)} 的子账号？禁用后该账号将无法以本门店身份下单或查看订单。`,
      confirmText: '确认禁用',
      success: (res) => {
        if (res.confirm) void doToggle()
      }
    })
  } else {
    void doToggle()
  }
}
</script>

<template>
  <view class="page members-page">
    <view v-if="!loading && !isOwner" class="card owner-only">
      <view class="owner-only__title">仅门店主账号（OWNER）可管理子账号</view>
      <view class="muted">当前门店角色为店员（STAFF）或未关联门店，无法查看与操作门店子账号。</view>
    </view>

    <template v-else>
      <view v-if="loading" class="skeleton members-skeleton" />

      <template v-else>
        <view class="card members-add">
          <view class="members-section-title">新增门店子账号（STAFF）</view>
          <view class="members-field">
            <text class="members-field__label">手机号</text>
            <input
              v-model="form.phone"
              class="members-field__input"
              type="number"
              maxlength="11"
              placeholder="请输入已注册用户的 11 位手机号"
            />
          </view>
          <view class="members-field">
            <text class="members-field__label">权限</text>
            <view class="members-perms">
              <view
                v-for="option in PERMISSION_OPTIONS"
                :key="option.value"
                class="members-perm"
                :class="{ 'is-active': form.permissions.includes(option.value) }"
                @tap="togglePermission(option.value)"
              >
                <text>{{ form.permissions.includes(option.value) ? '✓ ' : '' }}{{ option.label }}</text>
              </view>
            </view>
          </view>
          <view class="btn-primary members-add__btn" :class="{ 'is-disabled': submitting }" @tap="handleAdd">
            <text>{{ submitting ? '添加中…' : '添加子账号' }}</text>
          </view>
          <view class="members-tip">
            仅可将已注册的合作门店用户手机号加入本店子账号；OWNER 成员不可停用或修改角色。
          </view>
        </view>

        <view class="members-section-title members-section-title--list">
          本店成员（{{ members.length }}）
        </view>

        <view v-if="loadError" class="card members-error">
          <view class="muted">{{ loadError }}</view>
          <view class="btn-ghost members-error__btn" @tap="load">
            <text>重新加载</text>
          </view>
        </view>

        <view v-else-if="members.length === 0" class="empty-state">
          <view class="empty-state__icon">员</view>
          <view class="muted">暂无门店成员</view>
        </view>

        <view v-else>
          <view v-for="member in members" :key="String(member.id)" class="card member-card">
            <view class="member-card__main">
              <view class="member-card__head">
                <text class="member-card__name ellipsis">
                  {{ member.nickname || '未设置昵称' }}
                </text>
                <text class="member-card__role">
                  {{ member.memberRole === MEMBER_ROLE.OWNER ? '店主 OWNER' : '店员 STAFF' }}
                </text>
                <StatusBadge :status="member.status" :label="statusLabel(member.status)" />
              </view>
              <view class="member-card__phone num">{{ maskPhone(member.phone) }}</view>
              <view class="member-card__perms">
                <text v-if="member.permissions.length === 0" class="muted">未配置权限</text>
                <text v-for="perm in member.permissions" :key="perm" class="member-card__perm">
                  {{ permissionLabel(perm) }}
                </text>
              </view>
            </view>
            <view
              v-if="member.memberRole !== MEMBER_ROLE.OWNER"
              class="member-card__action"
              :class="{ 'is-disabled': togglingId === String(member.id) }"
              @tap="handleToggle(member)"
            >
              <text>
                {{
                  togglingId === String(member.id)
                    ? '处理中…'
                    : member.status === MEMBER_STATUS.ENABLED
                      ? '禁用'
                      : '启用'
                }}
              </text>
            </view>
          </view>
        </view>
      </template>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.members-page {
  padding: 24rpx $page-pad 64rpx;
}

.owner-only {
  margin-top: 48rpx;
  padding: 40rpx 28rpx;
  text-align: center;
}

.owner-only__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.members-skeleton {
  height: 360rpx;
  border-radius: $r-lg;
}

.members-add {
  margin-bottom: 20rpx;
}

.members-section-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 16rpx;
}

.members-section-title--list {
  margin: 24rpx 8rpx 16rpx;
}

.members-field {
  margin-bottom: 16rpx;
}

.members-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.members-field__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.members-perms {
  display: flex;
  gap: 16rpx;
}

.members-perm {
  min-height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  font-size: $fs-sm;
  color: $text-3;
}

.members-perm.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-medium;
}

.members-add__btn {
  margin-top: 8rpx;
}

.members-tip {
  margin-top: 16rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}

.members-error {
  text-align: center;
}

.members-error__btn {
  margin-top: 16rpx;
}

.member-card {
  display: flex;
  align-items: center;
  gap: 16rpx;
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.member-card__main {
  flex: 1;
  min-width: 0;
}

.member-card__head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10rpx;
}

.member-card__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
  max-width: 260rpx;
}

.member-card__role {
  font-size: $fs-aux;
  color: $text-3;
}

.member-card__phone {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.member-card__perms {
  margin-top: 8rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
}

.member-card__perm {
  @include badge($brand-50, $brand-700, $brand-200);
}

.member-card__action {
  flex-shrink: 0;
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  font-weight: $fw-medium;
}

.member-card__action.is-disabled {
  opacity: 0.6;
}
</style>
