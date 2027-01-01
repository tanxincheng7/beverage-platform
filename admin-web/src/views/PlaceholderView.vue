<script setup lang="ts">
import { useRoute } from 'vue-router'

const route = useRoute()
</script>

<template>
  <div class="page-card placeholder">
    <el-empty :description="route.meta.title ?? '功能模块'">
      <template #default>
        <p class="placeholder-desc">{{ route.meta.description ?? '该模块将在后续任务中接入真实业务接口。' }}</p>
        <el-tag type="info" effect="plain">Task 3.1b 接入</el-tag>
      </template>
    </el-empty>
  </div>
</template>

<style scoped>
.placeholder {
  min-height: 360px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.placeholder-desc {
  margin: 0 0 12px;
  color: var(--color-text-secondary);
  font-size: var(--font-size-sm);
  max-width: 420px;
  text-align: center;
}
</style>
