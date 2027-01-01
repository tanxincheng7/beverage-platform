<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { layoutChildren } from '@/router/routes'
import { ROLE_LABELS } from '@/types/auth'

const auth = useAuthStore()
const router = useRouter()

interface QuickEntry {
  path: string
  title: string
  icon: string
  group: string
  placeholder: boolean
}

const quickEntries = computed<QuickEntry[]>(() =>
  layoutChildren
    .filter((record) => record.path !== 'dashboard' && record.meta?.title && auth.hasRole(record.meta.roles))
    .map((record) => ({
      path: `/${record.path}`,
      title: record.meta?.title ?? '',
      icon: record.meta?.icon ?? 'Menu',
      group: record.meta?.group ?? '',
      placeholder: Boolean(record.meta?.placeholder)
    }))
)

function roleLabel(role: string): string {
  return ROLE_LABELS[role] ?? role
}

function go(path: string): void {
  void router.push(path)
}
</script>

<template>
  <div>
    <div class="page-card welcome">
      <div>
        <h2 class="welcome-title">你好，{{ auth.displayName }}</h2>
        <p class="welcome-sub">Sprint 3 管理后台已上线基础能力：账号权限、门店管理与商品价格配置；其余模块按计划分批接入。</p>
        <div class="roles">
          <span class="muted">当前角色：</span>
          <el-tag v-for="role in auth.roles" :key="role" size="small" effect="plain">{{ roleLabel(role) }}</el-tag>
          <span v-if="auth.roles.length === 0" class="muted">未分配后台角色</span>
        </div>
      </div>
      <div class="welcome-badge">Sprint 2 已封板 · v0.2.0</div>
    </div>

    <div class="section-title">我的可用模块</div>
    <div class="entry-grid">
      <button v-for="entry in quickEntries" :key="entry.path" type="button" class="entry-card" @click="go(entry.path)">
        <div class="entry-icon">
          <el-icon :size="20"><component :is="entry.icon" /></el-icon>
        </div>
        <div class="entry-body">
          <div class="entry-title">
            {{ entry.title }}
            <el-tag v-if="entry.placeholder" size="small" type="info" effect="plain">Task 3.1b 接入</el-tag>
          </div>
          <div class="entry-group">{{ entry.group }}</div>
        </div>
      </button>
    </div>
  </div>
</template>

<style scoped>
.welcome {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
  background: linear-gradient(135deg, var(--color-primary-soft), var(--color-bg-card) 60%);
}

.welcome-title {
  margin: 0 0 6px;
  font-size: var(--font-size-2xl);
}

.welcome-sub {
  margin: 0 0 12px;
  color: var(--color-text-secondary);
  font-size: var(--font-size-sm);
}

.roles {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.welcome-badge {
  padding: 6px 12px;
  border-radius: var(--radius-pill);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border);
  color: var(--color-text-secondary);
  font-size: var(--font-size-xs);
  white-space: nowrap;
}

.section-title {
  font-size: var(--font-size-lg);
  font-weight: 600;
  margin: 0 0 12px;
}

.entry-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 16px;
}

.entry-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-xs);
  cursor: pointer;
  text-align: left;
  transition: box-shadow 0.15s ease, border-color 0.15s ease, transform 0.15s ease;
}

.entry-card:hover {
  border-color: var(--color-primary);
  box-shadow: var(--shadow-md);
  transform: translateY(-1px);
}

.entry-icon {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-soft);
  color: var(--color-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.entry-body {
  min-width: 0;
}

.entry-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  color: var(--color-text-primary);
  flex-wrap: wrap;
}

.entry-group {
  margin-top: 2px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}
</style>
