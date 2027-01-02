<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { MEMBER_ROLE, STORE_AUTH_STATUS } from '@/constants/enums'
import { ROLE_LABELS } from '@/utils/labels'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()
const loading = ref(false)

const isOwner = computed(() => auth.storeContext?.memberRole === MEMBER_ROLE.OWNER)

const authStatusLabel = computed(() => {
  const status = auth.storeContext?.storeAuthStatus
  if (status === STORE_AUTH_STATUS.APPROVED) return '已认证'
  if (status === STORE_AUTH_STATUS.PENDING) return '待审核'
  if (status === STORE_AUTH_STATUS.REJECTED) return '已驳回'
  return '未入驻'
})

const roleLabels = computed(() => auth.roles.map((role) => ROLE_LABELS[role] ?? role))

async function refresh(): Promise<void> {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  loading.value = true
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap()
    }
    await auth.refreshStoreContext().catch(() => undefined)
  } catch {
    // 请求层已提示；401 会统一跳转登录页
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void refresh()
})

function handlePrivacyAccepted(): void {
  void refresh()
}

function goStoreSwitch(): void {
  uni.navigateTo({ url: '/pages/store/switch' })
}

function goStoreRegister(): void {
  uni.navigateTo({ url: '/pages/store/register' })
}

function goCart(): void {
  uni.navigateTo({ url: '/pages/cart/index' })
}

function goLegal(section: 'privacy' | 'sdk'): void {
  uni.navigateTo({ url: `/pages/legal/index?section=${section}` })
}

function handleLogout(): void {
  uni.showModal({
    title: '退出登录',
    content: '确认退出当前账号？',
    confirmText: '退出',
    success: (res) => {
      if (!res.confirm) {
        return
      }
      void (async () => {
        await auth.logout()
        cart.reset()
        uni.reLaunch({ url: '/pages/login/index' })
      })()
    }
  })
}

function handleAccountCancel(): void {
  uni.showModal({
    title: '账号注销',
    content:
      '经核查后端 AuthController 暂未提供自助账号注销接口，本入口已预留，待 Task 3.2b 补齐后端最小注销接口后接入身份核验、结清提示与注销受理。如需立即注销，请联系平台运营或业务员人工处理。',
    showCancel: false,
    confirmText: '我知道了'
  })
}
</script>

<template>
  <view class="page mine-page">
    <view class="mine-card card">
      <view class="mine-user">
        <view class="mine-user__avatar">
          <text class="mine-user__avatar-text">{{ auth.nickname.slice(0, 1) }}</text>
        </view>
        <view class="mine-user__info">
          <view class="mine-user__name ellipsis">{{ auth.nickname }}</view>
          <view class="mine-user__meta">
            <text v-if="auth.maskedPhone" class="num">{{ auth.maskedPhone }}</text>
            <text v-else>已登录账号</text>
          </view>
          <view class="mine-user__roles">
            <text v-for="role in roleLabels" :key="role" class="mine-role-tag">{{ role }}</text>
            <text v-if="roleLabels.length === 0" class="muted">暂无角色</text>
          </view>
        </view>
      </view>

      <view v-if="auth.storeContext" class="mine-store">
        <view class="mine-store__main">
          <view class="mine-store__name ellipsis">
            {{ auth.currentStore?.storeName || `门店 ${auth.storeContext.currentStoreId}` }}
          </view>
          <view class="mine-store__meta">
            <text>{{ isOwner ? '店主（OWNER）' : '店员（STAFF）' }}</text>
            <text class="mine-store__dot">·</text>
            <text>{{ authStatusLabel }}</text>
            <StatusBadge
              v-if="auth.storeContext.storeAuthStatus"
              :status="auth.storeContext.storeAuthStatus"
              :label="authStatusLabel"
              class="mine-store__badge"
            />
          </view>
        </view>
        <view class="mine-store__switch" @tap="goStoreSwitch">
          <text class="mine-store__switch-text">切换门店</text>
        </view>
      </view>

      <view v-else class="mine-no-store">
        <view class="mine-no-store__text">当前账号尚未关联门店，提交门店入驻资料后由平台审核认证。</view>
        <view class="btn-primary mine-no-store__btn" @tap="goStoreRegister">
          <text>申请门店入驻</text>
        </view>
      </view>
    </view>

    <view class="mine-store-banner" v-if="auth.storeContext?.storeAuthStatus !== STORE_AUTH_STATUS.APPROVED">
      <view class="mine-store-banner__text">
        <view class="strong">门店未认证，暂无法查看批发价</view>
        <view class="muted">
          {{
            auth.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.REJECTED
              ? '认证被驳回，请修改门店资料后重新联系审核'
              : auth.storeContext
                ? '上传营业执照并通过审核后解锁真实批发价'
                : '提交门店入驻资料，审核通过后解锁真实批发价'
          }}
        </view>
      </view>
      <view class="mine-store-banner__cta" @tap="goStoreRegister">
        <text>{{ auth.storeContext ? '查看资料' : '去入驻' }}</text>
      </view>
    </view>

    <view class="card mine-menu">
      <view class="mine-menu__row" @tap="goStoreRegister">
        <text class="mine-menu__label">门店资料 / 入驻认证</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row" @tap="goStoreSwitch">
        <text class="mine-menu__label">切换门店</text>
        <text class="mine-menu__value">{{ auth.stores.length }} 家</text>
      </view>
      <view class="mine-menu__row" @tap="goCart">
        <text class="mine-menu__label">购物车</text>
        <text class="mine-menu__value num">{{ cart.totalQty }} 箱</text>
      </view>
      <view class="mine-menu__row" @tap="goLegal('privacy')">
        <text class="mine-menu__label">用户隐私政策</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row" @tap="goLegal('sdk')">
        <text class="mine-menu__label">第三方 SDK 共享清单</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row" @tap="handleAccountCancel">
        <text class="mine-menu__label">账号注销</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row mine-menu__row--danger" @tap="handleLogout">
        <text class="mine-menu__label mine-menu__label--danger">退出登录</text>
      </view>
    </view>

    <view class="mine-footnote">
      订单中心、支付、账单与售后将在 Task 3.2b 接入；“我的”当前提供账号、角色、门店切换与隐私合规入口。
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.mine-page {
  padding: 24rpx $page-pad 64rpx;
}

.mine-card {
  margin-bottom: 16rpx;
}

.mine-user {
  display: flex;
  align-items: center;
}

.mine-user__avatar {
  width: 96rpx;
  height: 96rpx;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.mine-user__avatar-text {
  color: $brand-700;
  font-size: 40rpx;
  font-weight: $fw-semibold;
}

.mine-user__info {
  margin-left: 20rpx;
  min-width: 0;
  flex: 1;
}

.mine-user__name {
  font-size: 34rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.mine-user__meta {
  margin-top: 4rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.mine-user__roles {
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  margin-top: 8rpx;
}

.mine-role-tag {
  @include badge($brand-50, $brand-700, $brand-200);
}

.mine-store {
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.mine-store__main {
  min-width: 0;
  flex: 1;
}

.mine-store__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.mine-store__meta {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
}

.mine-store__dot {
  color: $text-disabled;
}

.mine-store__switch {
  flex-shrink: 0;
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
}

.mine-store__switch-text {
  font-size: $fs-sm;
  color: $brand-700;
  font-weight: $fw-medium;
}

.mine-no-store {
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 2rpx solid $border-subtle;
}

.mine-no-store__text {
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.6;
}

.mine-no-store__btn {
  margin-top: 16rpx;
}

.mine-store-banner {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 20rpx 24rpx;
  margin-bottom: 16rpx;
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  border-radius: $r-md;
}

.mine-store-banner__text {
  flex: 1;
  min-width: 0;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.mine-store-banner__cta {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 20rpx;
  border-radius: $r-full;
  background: $amber-500;
  color: $gray-0;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.mine-menu {
  padding: 0 24rpx;
}

.mine-menu__row {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 2rpx solid $border-subtle;
}

.mine-menu__row:last-child {
  border-bottom: 0;
}

.mine-menu__label {
  font-size: $fs-base;
  color: $text-1;
}

.mine-menu__label--danger {
  color: $danger-700;
}

.mine-menu__value {
  font-size: $fs-sm;
  color: $text-3;
}

.mine-menu__arrow {
  font-size: 36rpx;
  color: $text-disabled;
}

.mine-footnote {
  margin-top: 24rpx;
  padding: 0 8rpx;
  font-size: $fs-aux;
  line-height: 1.7;
  color: $text-4;
}
</style>
