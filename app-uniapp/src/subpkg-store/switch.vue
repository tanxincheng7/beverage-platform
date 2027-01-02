<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import type { StoreSummaryVo } from '@/types/auth'
import { MEMBER_ROLE, MEMBER_STATUS } from '@/constants/enums'
import { statusLabel } from '@/utils/labels'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()
const loading = ref(false)
const switchingId = ref('')

const stores = computed<StoreSummaryVo[]>(() => auth.stores)
const currentStoreId = computed(() => (auth.storeContext ? String(auth.storeContext.currentStoreId) : ''))

async function load(): Promise<void> {
  loading.value = true
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap()
    }
  } catch {
    // 请求层已提示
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

async function handleSelect(store: StoreSummaryVo): Promise<void> {
  if (switchingId.value) {
    return
  }
  if (String(store.storeId) === currentStoreId.value) {
    uni.showToast({ title: '已是当前门店', icon: 'none' })
    return
  }
  if (store.memberStatus !== MEMBER_STATUS.ENABLED) {
    uni.showToast({ title: '该门店成员关系已禁用，不可切换', icon: 'none' })
    return
  }
  switchingId.value = String(store.storeId)
  try {
    await auth.switchStore(store.storeId)
    cart.reset()
    uni.showToast({ title: '已切换门店', icon: 'none' })
    setTimeout(() => {
      uni.navigateBack({ delta: 1 })
    }, 400)
  } catch {
    // 403 AUTH_403_003 等由请求层提示
  } finally {
    switchingId.value = ''
  }
}

function goRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}
</script>

<template>
  <view class="page store-switch-page">
    <view class="store-switch-head">
      <view class="store-switch-title">我关联的门店</view>
      <view class="muted">切换门店后，商品价格、购物车与订单均按新门店实时计算</view>
    </view>

    <view v-if="stores.length === 0 && !loading" class="empty-state">
      <view class="empty-state__icon">门店</view>
      <view class="muted">当前账号尚未关联任何门店</view>
      <view class="btn-primary store-switch-apply" @tap="goRegister">
        <text>申请门店入驻</text>
      </view>
    </view>

    <view v-else class="store-switch-list">
      <view
        v-for="store in stores"
        :key="String(store.storeId)"
        class="card store-switch-item"
        :class="{ 'is-current': String(store.storeId) === currentStoreId }"
        @tap="handleSelect(store)"
      >
        <view class="store-switch-item__main">
          <view class="store-switch-item__name-row">
            <text class="store-switch-item__name ellipsis">{{ store.storeName }}</text>
            <text v-if="String(store.storeId) === currentStoreId" class="store-switch-item__current">当前</text>
            <text v-if="store.isDefault" class="store-switch-item__default">默认</text>
          </view>
          <view class="store-switch-item__meta">
            <text>{{ store.storeNo }}</text>
            <text>·</text>
            <text>{{ store.memberRole === MEMBER_ROLE.OWNER ? '店主 OWNER' : '店员 STAFF' }}</text>
            <text>·</text>
            <StatusBadge :status="store.authStatus" :label="statusLabel(store.authStatus)" />
            <StatusBadge v-if="store.memberStatus !== MEMBER_STATUS.ENABLED" status="DISABLED" />
          </view>
        </view>
        <view class="store-switch-item__action">
          <text v-if="switchingId === String(store.storeId)" class="muted">切换中…</text>
          <text v-else-if="String(store.storeId) === currentStoreId" class="store-switch-item__check">✓</text>
          <text v-else class="store-switch-item__arrow">›</text>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.store-switch-page {
  padding: 24rpx $page-pad 64rpx;
}

.store-switch-head {
  margin-bottom: 20rpx;
}

.store-switch-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 6rpx;
}

.store-switch-apply {
  margin-top: 24rpx;
  min-width: 300rpx;
}

.store-switch-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.store-switch-item.is-current {
  border-color: $brand-600;
  background: $brand-50;
}

.store-switch-item__main {
  min-width: 0;
  flex: 1;
}

.store-switch-item__name-row {
  display: flex;
  align-items: center;
  gap: 10rpx;
  flex-wrap: wrap;
}

.store-switch-item__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
  max-width: 100%;
}

.store-switch-item__current,
.store-switch-item__default {
  @include badge($brand-50, $brand-700, $brand-200);
}

.store-switch-item__meta {
  margin-top: 10rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.store-switch-item__action {
  flex-shrink: 0;
  width: $hit-min;
  height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: flex-end;
}

.store-switch-item__check {
  color: $brand-600;
  font-size: 40rpx;
  font-weight: $fw-bold;
}

.store-switch-item__arrow {
  color: $text-disabled;
  font-size: 40rpx;
}
</style>
