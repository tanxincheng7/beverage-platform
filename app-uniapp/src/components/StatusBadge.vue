<script setup lang="ts">
import { computed } from 'vue'
import { statusClass, statusLabel } from '@/utils/labels'

const props = defineProps<{
  status?: string | null
  label?: string
}>()

const text = computed(() => props.label ?? statusLabel(props.status))
const cls = computed(() => statusClass(props.status))
</script>

<template>
  <view class="status-badge" :class="cls">{{ text }}</view>
</template>

<style scoped lang="scss">
.status-badge {
  display: inline-flex;
}
</style>
