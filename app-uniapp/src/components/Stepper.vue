<script setup lang="ts">
const props = withDefaults(
  defineProps<{
    value: number
    disabled?: boolean
    loading?: boolean
    mini?: boolean
  }>(),
  {
    disabled: false,
    loading: false,
    mini: false
  }
)

const emit = defineEmits<{
  (e: 'change', next: number): void
}>()

function onMinus(): void {
  if (props.disabled || props.loading) {
    return
  }
  if (props.value <= 0) {
    return
  }
  emit('change', props.value - 1)
}

function onPlus(): void {
  if (props.disabled || props.loading) {
    return
  }
  emit('change', props.value + 1)
}
</script>

<template>
  <view class="stepper" :class="{ 'stepper--mini': mini }">
    <view
      class="stepper__btn stepper__btn--minus"
      :class="{ 'is-disabled': disabled || loading || value <= 0 }"
      @tap.stop="onMinus"
    >
      <view class="stepper__btn-ico">−</view>
    </view>
    <view class="stepper__num num">{{ value }}</view>
    <view
      class="stepper__btn"
      :class="{ 'is-disabled': disabled || loading }"
      @tap.stop="onPlus"
    >
      <view class="stepper__btn-ico">+</view>
    </view>
  </view>
</template>

<style scoped lang="scss">
.stepper--mini .stepper__btn-ico {
  width: 48rpx;
  height: 48rpx;
  font-size: 32rpx;
}

.stepper--mini .stepper__num {
  width: 56rpx;
  font-size: 28rpx;
}
</style>
