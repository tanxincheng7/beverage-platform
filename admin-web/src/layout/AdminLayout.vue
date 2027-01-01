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
    <el-aside :width="collapsed ? 'var(--layout-sidebar-collapsed-width)' : 'var(--layout-sidebar-width)'" class="sidebar">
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
          background-color="transparent"
          text-color="var(--layout-sidebar-text)"
          active-text-color="var(--layout-sidebar-text-active)"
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
      <el-header class="topbar">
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
      <el-main class="content">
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
  background: var(--layout-sidebar-bg);
  color: var(--layout-sidebar-text);
  display: flex;
  flex-direction: column;
  transition: width 0.2s ease;
  overflow: hidden;
}

.logo {
  height: var(--layout-topbar-height);
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 14px;
  background: var(--layout-logo-bg);
  color: #fff;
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
  border-radius: var(--radius-sm);
  background: var(--color-primary);
  font-size: 15px;
}

.logo-text {
  font-size: 15px;
  letter-spacing: 0.5px;
}

.menu-scroll {
  flex: 1;
}

.side-menu {
  border-right: none;
}

.side-menu :deep(.el-sub-menu__title:hover),
.side-menu :deep(.el-menu-item:hover) {
  background-color: var(--layout-sidebar-bg-hover);
}

.side-menu :deep(.el-menu-item.is-active) {
  background-color: var(--layout-sidebar-active-bg);
  color: var(--layout-sidebar-text-active);
}

.main-container {
  min-width: 0;
  flex-direction: column;
}

.topbar {
  height: var(--layout-topbar-height);
  background: var(--layout-topbar-bg);
  color: var(--layout-topbar-text);
  border-bottom: 1px solid var(--layout-topbar-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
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
  font-size: var(--font-size-lg);
  font-weight: 600;
}

.user-name {
  font-weight: 500;
  color: var(--color-text-primary);
}

.role-tag {
  border-radius: var(--radius-pill);
}

.content {
  background: var(--color-bg-page);
  padding: var(--space-5);
  overflow: auto;
}
</style>
