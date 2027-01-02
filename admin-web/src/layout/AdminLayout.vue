<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Fold, Folder, Expand, SwitchButton } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { confirmAction } from '@/utils/confirm'
import { layoutChildren } from '@/router/routes'
import { ROLE_LABELS } from '@/types/auth'

interface MenuItem {
  path: string
  title: string
  icon: string
}

interface MenuGroup {
  title: string
  order: number
  items: MenuItem[]
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const collapsed = ref(false)

const menuGroups = computed<MenuGroup[]>(() => {
  const map = new Map<string, MenuGroup>()
  layoutChildren.forEach((record) => {
    const meta = record.meta
    if (!meta?.title) {
      return
    }
    if (!auth.hasRole(meta.roles)) {
      return
    }
    const groupTitle = meta.group ?? '其他'
    let group = map.get(groupTitle)
    if (!group) {
      group = { title: groupTitle, order: meta.groupOrder ?? 99, items: [] }
      map.set(groupTitle, group)
    }
    group.items.push({
      path: `/${record.path}`,
      title: meta.title,
      icon: meta.icon ?? 'Menu'
    })
  })
  return Array.from(map.values()).sort((a, b) => a.order - b.order)
})

const currentTitle = computed(() => route.meta.title ?? '')

function roleLabel(role: string): string {
  return ROLE_LABELS[role] ?? role
}

async function handleLogout(): Promise<void> {
  if (!(await confirmAction('确认退出当前登录账号？', '退出登录', '退出'))) {
    return
  }
  await auth.logout()
  await router.replace('/login')
}
</script>

<template>
  <el-container class="admin-layout">
    <el-aside
      :width="collapsed ? 'var(--sidebar-w-collapsed)' : 'var(--sidebar-w)'"
      class="sidebar app-sidebar"
      :class="{ 'is-collapsed': collapsed }"
    >
      <div class="logo">
        <span class="logo-mark">饮</span>
        <span v-if="!collapsed" class="logo-text">饮料订货管理后台</span>
      </div>
      <el-scrollbar class="menu-scroll">
        <el-menu
          :default-active="route.path"
          :collapse="collapsed"
          :collapse-transition="false"
          router
          class="side-menu"
        >
          <el-sub-menu v-for="group in menuGroups" :key="group.title" :index="group.title">
            <template #title>
              <el-icon><Folder /></el-icon>
              <span>{{ group.title }}</span>
            </template>
            <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
              <el-icon><component :is="item.icon" /></el-icon>
              <template #title>{{ item.title }}</template>
            </el-menu-item>
          </el-sub-menu>
        </el-menu>
      </el-scrollbar>
    </el-aside>

    <el-container class="main-container">
      <el-header class="topbar app-topbar">
        <div class="topbar-left">
          <el-button text circle :aria-label="collapsed ? '展开菜单' : '收起菜单'" @click="collapsed = !collapsed">
            <el-icon :size="18"><Expand v-if="collapsed" /><Fold v-else /></el-icon>
          </el-button>
          <span class="current-title">{{ currentTitle }}</span>
        </div>
        <div class="topbar-right">
          <span class="user-name">{{ auth.displayName }}</span>
          <el-tag v-for="role in auth.roles" :key="role" size="small" effect="plain" class="role-tag">
            {{ roleLabel(role) }}
          </el-tag>
          <el-button text type="primary" :icon="SwitchButton" @click="handleLogout">退出登录</el-button>
        </div>
      </el-header>
      <el-main class="content app-content">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.admin-layout {
  height: 100vh;
  width: 100%;
}

.sidebar {
  display: flex;
  flex-direction: column;
  transition: width 0.2s var(--ease-in-out);
  overflow: hidden;
}

.logo {
  height: var(--topbar-h);
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 14px;
  background: var(--bg-surface);
  color: var(--text-1);
  border-bottom: 1px solid var(--border-subtle);
  font-weight: 600;
  white-space: nowrap;
  flex-shrink: 0;
}

.logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: var(--r-sm);
  background: var(--brand-600);
  color: var(--gray-0);
  font-size: 15px;
  box-shadow: var(--shadow-brand);
}

.logo-text {
  font-size: var(--fs-16);
  letter-spacing: 0.5px;
}

.menu-scroll {
  flex: 1;
}

.side-menu {
  border-right: none;
}

.main-container {
  min-width: 0;
  flex-direction: column;
}

.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.topbar-left,
.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.current-title {
  font-size: var(--fs-16);
  font-weight: 600;
  color: var(--text-1);
}

.user-name {
  font-weight: 500;
  color: var(--text-1);
  font-size: var(--fs-13);
}

.role-tag {
  border-radius: var(--r-full);
}

.content {
  overflow: auto;
}
</style>
