<script setup lang="ts">
import { ref } from 'vue'
import { PRIVACY_POLICY_SUMMARY, THIRD_PARTY_SDK_SUMMARY } from '@/content/legal'
import { acceptPrivacy, isPrivacyAccepted } from '@/utils/token'

const emit = defineEmits<{
  (e: 'accepted'): void
}>()

const visible = ref(!isPrivacyAccepted())
const section = ref<'none' | 'privacy' | 'sdk'>('none')
const refused = ref(false)

function toggleSection(target: 'privacy' | 'sdk'): void {
  section.value = section.value === target ? 'none' : target
}

function handleAgree(): void {
  acceptPrivacy()
  visible.value = false
  refused.value = false
  emit('accepted')
}

function handleRefuse(): void {
  refused.value = true
  if (section.value === 'none') {
    section.value = 'privacy'
  }
}
</script>

<template>
  <view v-if="visible" class="privacy-gate" @touchmove.stop.prevent>
    <view class="privacy-gate__mask" />
    <view class="privacy-gate__dialog">
      <view class="privacy-gate__title">用户隐私政策与第三方 SDK 说明</view>
      <view class="privacy-gate__intro">
        欢迎使用饮料整箱订货。在您点击“同意并继续”前，我们不会初始化任何第三方 SDK，也不会发出业务请求或收集您的个人信息。请阅读并了解以下内容：
      </view>

      <view class="privacy-gate__links">
        <view class="privacy-gate__link-btn" @tap="toggleSection('privacy')">
          <text class="privacy-gate__link-text">
            {{ section === 'privacy' ? '收起《隐私政策》' : '查看《隐私政策》' }}
          </text>
        </view>
        <view class="privacy-gate__link-btn" @tap="toggleSection('sdk')">
          <text class="privacy-gate__link-text">
            {{ section === 'sdk' ? '收起《第三方 SDK 清单》' : '查看《第三方 SDK 清单》' }}
          </text>
        </view>
      </view>

      <scroll-view v-if="section !== 'none'" scroll-y class="privacy-gate__content">
        <view v-if="section === 'privacy'">
          <view v-for="(item, index) in PRIVACY_POLICY_SUMMARY" :key="index" class="privacy-gate__section">
            <view class="privacy-gate__heading">{{ item.heading }}</view>
            <view v-for="(paragraph, pIndex) in item.paragraphs" :key="pIndex" class="privacy-gate__paragraph">
              {{ paragraph }}
            </view>
          </view>
        </view>
        <view v-else>
          <view v-for="(item, index) in THIRD_PARTY_SDK_SUMMARY" :key="index" class="privacy-gate__section">
            <view class="privacy-gate__heading">{{ item.heading }}</view>
            <view v-for="(paragraph, pIndex) in item.paragraphs" :key="pIndex" class="privacy-gate__paragraph">
              {{ paragraph }}
            </view>
          </view>
        </view>
      </scroll-view>

      <view v-if="refused" class="privacy-gate__refuse-hint">
        不同意隐私政策将无法使用门店订货、购物车与结算等业务功能。您可先查看上方政策正文后再作选择。
      </view>

      <view class="privacy-gate__actions">
        <view class="privacy-gate__btn privacy-gate__btn--ghost" @tap="handleRefuse">
          <text>暂不同意</text>
        </view>
        <view class="privacy-gate__btn privacy-gate__btn--primary" @tap="handleAgree">
          <text>同意并继续</text>
        </view>
      </view>
    </view>
  </view>
</template>

<style scoped lang="scss">
.privacy-gate {
  position: fixed;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  z-index: 9999;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32rpx;
}

.privacy-gate__mask {
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  background: rgba($gray-900, 0.55);
}

.privacy-gate__dialog {
  position: relative;
  width: 100%;
  max-height: 88vh;
  overflow-y: auto;
  background: $bg-surface;
  border-radius: $r-xl;
  box-shadow: $shadow-lg;
  padding: 40rpx 32rpx 32rpx;
}

.privacy-gate__title {
  text-align: center;
  font-size: 36rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.privacy-gate__intro {
  margin-top: 20rpx;
  font-size: $fs-base;
  line-height: 1.65;
  color: $text-3;
}

.privacy-gate__links {
  display: flex;
  gap: 16rpx;
  margin-top: 20rpx;
}

.privacy-gate__link-btn {
  flex: 1;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 12rpx;
  border-radius: $r-md;
  background: $brand-50;
  border: 2rpx solid $brand-200;
}

.privacy-gate__link-text {
  font-size: $fs-sm;
  font-weight: $fw-medium;
  color: $brand-700;
  text-align: center;
}

.privacy-gate__content {
  margin-top: 16rpx;
  max-height: 42vh;
  padding: 20rpx;
  background: $gray-50;
  border-radius: $r-md;
}

.privacy-gate__section {
  margin-bottom: 16rpx;
}

.privacy-gate__heading {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 8rpx;
}

.privacy-gate__paragraph {
  font-size: 24rpx;
  line-height: 1.65;
  color: $text-3;
  margin-bottom: 8rpx;
}

.privacy-gate__refuse-hint {
  margin-top: 16rpx;
  padding: 16rpx;
  border-radius: $r-sm;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.privacy-gate__actions {
  display: flex;
  gap: 16rpx;
  margin-top: 24rpx;
}

.privacy-gate__btn {
  flex: 1;
  height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: $r-md;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.privacy-gate__btn--ghost {
  background: $brand-50;
  color: $brand-700;
  border: 2rpx solid $brand-200;
}

.privacy-gate__btn--primary {
  background: $brand-600;
  color: $gray-0;
  box-shadow: $shadow-brand;
}
</style>
