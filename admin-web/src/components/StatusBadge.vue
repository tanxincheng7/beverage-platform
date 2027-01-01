<script setup lang="ts">
import { computed } from 'vue'
import { statusBadgeClass, statusLabel } from '@/utils/status'

const props = defineProps<{
  status: string | null | undefined
  label?: string
}>()

const text = computed(() => props.label ?? statusLabel(props.status))
const cls = computed(() => statusBadgeClass(props.status))
</script>

<template>
  <span class="badge status-badge" :class="cls">{{ text }}</span>
</template>

<style scoped>
.status-badge {
  vertical-align: middle;
}
</style>
