<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { useAuthStore } from '@/stores/auth'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()

onShow(() => {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
  }
})

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}
</script>

<template>
  <view class="page order-list-page">
    <view class="empty-state">
      <view class="empty-state__icon">订单</view>
      <view class="order-list-title">订单中心</view>
      <view class="order-list-desc">
        订单列表、订单详情、支付与售后将在 Task 3.2b 接入；当前版本已完成购物车、确认订单与现结下单闭环。
      </view>
      <view class="btn-ghost order-list-btn" @tap="goHome">
        <text>去首页订货</text>
      </view>
    </view>
    <PrivacyGate />
  </view>
</template>

<style scoped lang="scss">
.order-list-page {
  padding: 24rpx $page-pad;
}

.order-list-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.order-list-desc {
  margin-top: 12rpx;
  text-align: center;
  font-size: $fs-sm;
  line-height: 1.7;
  color: $text-4;
}

.order-list-btn {
  margin-top: 28rpx;
  min-width: 280rpx;
  padding: 0 32rpx;
}
</style>
