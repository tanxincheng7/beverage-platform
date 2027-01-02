<script setup lang="ts">
withDefaults(
  defineProps<{
    visible: boolean
    price?: string | null
    suffix?: string
    size?: 'sm' | 'md' | 'lg'
  }>(),
  {
    price: null,
    suffix: '/箱',
    size: 'md'
  }
)
</script>

<template>
  <view class="price-display" :class="`price-display--${size}`">
    <template v-if="visible && price !== null && price !== undefined && price !== ''">
      <text class="price-display__currency">¥</text>
      <text class="price-display__amount num">{{ price }}</text>
      <text v-if="suffix" class="price-display__suffix">{{ suffix }}</text>
    </template>
    <template v-else-if="!visible">
      <text class="price-display__amount price-display__placeholder num">??.? </text>
      <text class="price-display__hint">认证后可见</text>
    </template>
    <text v-else class="price-display__amount num">—</text>
  </view>
</template>

<style scoped lang="scss">
.price-display {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  color: $gray-900;
}

.price-display__currency {
  font-family: $font-num;
  font-weight: $fw-semibold;
  margin-right: 2rpx;
}

.price-display__amount {
  font-family: $font-num;
  font-variant-numeric: tabular-nums lining-nums;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.price-display__suffix {
  margin-left: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.price-display__placeholder,
.price-display__hint {
  color: $text-disabled;
}

.price-display__hint {
  margin-left: 8rpx;
  font-size: $fs-badge;
}

.price-display--sm .price-display__amount {
  font-size: $fs-title;
}

.price-display--sm .price-display__currency {
  font-size: $fs-sm;
}

.price-display--sm .price-display__hint {
  font-size: 20rpx;
}

.price-display--md .price-display__amount {
  font-size: $fs-qty;
}

.price-display--md .price-display__currency {
  font-size: $fs-sm;
}

.price-display--lg .price-display__amount {
  font-size: $fs-money;
}

.price-display--lg .price-display__currency {
  font-size: $fs-base;
}
</style>
