<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { PRIVACY_POLICY_SUMMARY, THIRD_PARTY_SDK_SUMMARY } from '@/content/legal'

const activeSection = ref<'privacy' | 'sdk' | 'all'>('all')

onLoad((options) => {
  const section = options?.section
  if (section === 'privacy' || section === 'sdk') {
    activeSection.value = section
  }
})

const sections = computed(() => {
  if (activeSection.value === 'privacy') {
    return [{ key: 'privacy', title: '用户隐私政策（简版）', items: PRIVACY_POLICY_SUMMARY }]
  }
  if (activeSection.value === 'sdk') {
    return [{ key: 'sdk', title: '第三方 SDK 共享清单（简版）', items: THIRD_PARTY_SDK_SUMMARY }]
  }
  return [
    { key: 'privacy', title: '用户隐私政策（简版）', items: PRIVACY_POLICY_SUMMARY },
    { key: 'sdk', title: '第三方 SDK 共享清单（简版）', items: THIRD_PARTY_SDK_SUMMARY }
  ]
})
</script>

<template>
  <view class="page legal-page">
    <view class="legal-tabs">
      <view
        class="legal-tabs__item"
        :class="{ 'is-active': activeSection === 'all' }"
        @tap="activeSection = 'all'"
      >
        <text>全部</text>
      </view>
      <view
        class="legal-tabs__item"
        :class="{ 'is-active': activeSection === 'privacy' }"
        @tap="activeSection = 'privacy'"
      >
        <text>隐私政策</text>
      </view>
      <view
        class="legal-tabs__item"
        :class="{ 'is-active': activeSection === 'sdk' }"
        @tap="activeSection = 'sdk'"
      >
        <text>第三方 SDK 清单</text>
      </view>
    </view>

    <view v-for="section in sections" :key="section.key" class="card legal-card">
      <view class="legal-card__title">{{ section.title }}</view>
      <view v-for="(item, index) in section.items" :key="index" class="legal-block">
        <view class="legal-block__heading">{{ item.heading }}</view>
        <view v-for="(paragraph, pIndex) in item.paragraphs" :key="pIndex" class="legal-block__paragraph">
          {{ paragraph }}
        </view>
      </view>
    </view>

    <view class="legal-footnote">
      说明：以上为对齐 docs/compliance 的简版正文；正式上线前由运营主体替换占位信息并公示完整版《用户隐私政策》与《第三方 SDK 共享清单》。当前版本未集成任何商业地图 SDK，未启用第三方广告/统计/推送 SDK。
    </view>
  </view>
</template>

<style scoped lang="scss">
.legal-page {
  padding: 24rpx $page-pad 64rpx;
}

.legal-tabs {
  display: flex;
  gap: 12rpx;
  margin-bottom: 20rpx;
}

.legal-tabs__item {
  flex: 1;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: $r-md;
  background: $bg-surface;
  border: 2rpx solid $border-subtle;
  color: $text-3;
  font-size: $fs-sm;
}

.legal-tabs__item.is-active {
  color: $brand-700;
  background: $brand-50;
  border-color: $brand-600;
  font-weight: $fw-semibold;
}

.legal-card {
  margin-bottom: 20rpx;
}

.legal-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 16rpx;
}

.legal-block {
  margin-bottom: 20rpx;
}

.legal-block__heading {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 8rpx;
}

.legal-block__paragraph {
  font-size: $fs-sm;
  line-height: 1.7;
  color: $text-3;
  margin-bottom: 8rpx;
}

.legal-footnote {
  padding: 20rpx;
  border-radius: $r-md;
  background: $gray-50;
  color: $text-4;
  font-size: $fs-aux;
  line-height: 1.7;
}
</style>
