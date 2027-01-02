<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const form = reactive({
  phone: '',
  password: ''
})
const agreed = ref(false)
const submitting = ref(false)

function validate(): string | null {
  if (!/^1\d{10}$/.test(form.phone.trim())) {
    return '请输入 11 位手机号'
  }
  if (!form.password) {
    return '请输入登录密码'
  }
  if (!agreed.value) {
    return '请先阅读并勾选同意《用户隐私政策》与《第三方 SDK 清单》'
  }
  return null
}

async function handleLogin(): Promise<void> {
  if (submitting.value) {
    return
  }
  const error = validate()
  if (error) {
    uni.showToast({ title: error, icon: 'none' })
    return
  }
  submitting.value = true
  try {
    await auth.login(form.phone.trim(), form.password)
    cart.reset()
    if (auth.storeContext) {
      uni.switchTab({ url: '/pages/index/index' })
    } else {
      uni.reLaunch({ url: '/pages/store/register' })
    }
  } catch {
    // 错误提示由 request 层统一展示（AUTH_401_002 等）
  } finally {
    submitting.value = false
  }
}

function handleWechatLogin(): void {
  // 后端 AuthController 尚未提供微信登录接口，这里仅保留 wx.login 入口提示，不调用任何微信 SDK 能力
  uni.showToast({ title: '微信登录待后端接口接入，请使用手机号密码登录', icon: 'none' })
}

function openLegal(): void {
  uni.navigateTo({ url: '/pages/legal/index' })
}
</script>

<template>
  <view class="page login-page">
    <view class="login-hero">
      <view class="login-hero__logo">
        <text class="login-hero__logo-text">饮</text>
      </view>
      <view class="login-hero__title">饮料整箱订货</view>
      <view class="login-hero__subtitle">合作门店专属 B2B 批发订货平台</view>
    </view>

    <view class="login-card card">
      <view class="login-field">
        <text class="login-field__label">手机号</text>
        <input
          v-model="form.phone"
          class="login-field__input"
          type="number"
          maxlength="11"
          placeholder="请输入手机号"
          placeholder-class="login-placeholder"
        />
      </view>
      <view class="login-field">
        <text class="login-field__label">登录密码</text>
        <input
          v-model="form.password"
          class="login-field__input"
          password
          maxlength="64"
          placeholder="请输入登录密码"
          placeholder-class="login-placeholder"
          @confirm="handleLogin"
        />
      </view>

      <view class="login-agreement" @tap="agreed = !agreed">
        <view class="login-agreement__check" :class="{ 'is-checked': agreed }">
          <text v-if="agreed" class="login-agreement__tick">✓</text>
        </view>
        <view class="login-agreement__text">
          我已阅读并同意
          <text class="login-agreement__link" @tap.stop="openLegal">《用户隐私政策》</text>
          与
          <text class="login-agreement__link" @tap.stop="openLegal">《第三方 SDK 清单》</text>
        </view>
      </view>

      <view class="btn-primary login-submit" :class="{ 'is-disabled': submitting }" @tap="handleLogin">
        <text>{{ submitting ? '登录中…' : '登录' }}</text>
      </view>

      <!-- #ifdef MP-WEIXIN -->
      <view class="login-wx-btn" @tap="handleWechatLogin">
        <text class="login-wx-btn__text">微信一键登录（接口待接入）</text>
      </view>
      <!-- #endif -->

      <view class="login-tip">未开通账号的合作门店请联系业务员或平台运营开通后再登录。</view>
    </view>

    <PrivacyGate />
  </view>
</template>

<style scoped lang="scss">
.login-page {
  padding: 80rpx 32rpx 48rpx;
}

.login-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding-bottom: 48rpx;
}

.login-hero__logo {
  width: 128rpx;
  height: 128rpx;
  border-radius: $r-xl;
  background: $brand-600;
  box-shadow: $shadow-brand;
  display: flex;
  align-items: center;
  justify-content: center;
}

.login-hero__logo-text {
  color: $gray-0;
  font-size: 56rpx;
  font-weight: $fw-bold;
}

.login-hero__title {
  margin-top: 24rpx;
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.login-hero__subtitle {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.login-card {
  border-radius: $r-xl;
  padding: 32rpx 28rpx;
}

.login-field {
  margin-bottom: 24rpx;
}

.login-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 10rpx;
}

.login-field__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-list;
  color: $text-1;
}

.login-placeholder {
  color: $text-disabled;
}

.login-agreement {
  display: flex;
  align-items: flex-start;
  min-height: $hit-min;
  padding: 8rpx 0;
}

.login-agreement__check {
  width: 40rpx;
  height: 40rpx;
  margin-top: 6rpx;
  margin-right: 12rpx;
  flex-shrink: 0;
  border-radius: $r-xs;
  border: 2rpx solid $border-strong;
  background: $bg-surface;
  display: flex;
  align-items: center;
  justify-content: center;
}

.login-agreement__check.is-checked {
  background: $brand-600;
  border-color: $brand-600;
}

.login-agreement__tick {
  color: $gray-0;
  font-size: 28rpx;
  font-weight: $fw-semibold;
  line-height: 1;
}

.login-agreement__text {
  font-size: $fs-sm;
  line-height: 1.6;
  color: $text-3;
}

.login-agreement__link {
  color: $brand-600;
}

.login-submit {
  margin-top: 8rpx;
}

.login-wx-btn {
  margin-top: 20rpx;
  height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: $r-md;
  background: $success-50;
  border: 2rpx solid $success-200;
}

.login-wx-btn__text {
  color: $success-700;
  font-size: $fs-base;
  font-weight: $fw-medium;
}

.login-tip {
  margin-top: 24rpx;
  text-align: center;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}
</style>
