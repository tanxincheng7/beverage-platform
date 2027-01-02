<script setup lang="ts">
import { computed } from 'vue'
import { getStatusBarHeight } from '@/utils/platform'

const props = withDefaults(
  defineProps<{
    title?: string
    showBack?: boolean
    background?: string
    textColor?: string
    transparent?: boolean
  }>(),
  {
    title: '',
    showBack: true,
    background: '',
    textColor: '',
    transparent: false
  }
)

const statusBarHeight = getStatusBarHeight()

const headerStyle = computed(() => {
  const style: Record<string, string> = {
    paddingTop: `${statusBarHeight}px`
  }
  if (props.background) {
    style.backgroundColor = props.background
  }
  if (props.textColor) {
    style.color = props.textColor
  }
  return style
})

function goBack(): void {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack({ delta: 1 })
  } else {
    uni.switchTab({ url: '/pages/index/index' })
  }
}
</script>

<template>
  <view class="page-header" :class="{ 'page-header--transparent': transparent }" :style="headerStyle">
    <view class="page-header__bar">
      <view v-if="showBack" class="page-header__back" @tap="goBack">
        <text class="page-header__back-icon">‹</text>
      </view>
      <view v-else class="page-header__spacer" />
      <view class="page-header__title">
        <slot>{{ title }}</slot>
      </view>
      <view class="page-header__right">
        <slot name="right" />
      </view>
    </view>
  </view>
</template>

<style scoped lang="scss">
.page-header {
  position: sticky;
  top: 0;
  z-index: 80;
  background: $bg-surface;
  border-bottom: 2rpx solid $border-subtle;
}

.page-header--transparent {
  background: transparent;
  border-bottom-color: transparent;
}

.page-header__bar {
  height: $nav-h;
  display: flex;
  align-items: center;
  padding: 0 $page-pad;
}

.page-header__back,
.page-header__spacer {
  width: $hit-min;
  height: $hit-min;
  flex-shrink: 0;
  display: flex;
  align-items: center;
}

.page-header__back {
  justify-content: flex-start;
  margin-left: -20rpx;
}

.page-header__back-icon {
  font-size: 56rpx;
  line-height: 1;
  color: $text-1;
  padding: 0 20rpx;
}

.page-header__title {
  flex: 1;
  min-width: 0;
  text-align: center;
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.page-header__right {
  min-width: $hit-min;
  height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-shrink: 0;
}
</style>
