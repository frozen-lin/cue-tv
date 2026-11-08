<script setup lang="ts">
import { computed } from 'vue'
import AppShell from './components/AppShell.vue'
import ToastHost from './components/ToastHost.vue'
import ControlView from './views/ControlView.vue'
import DeviceView from './views/DeviceView.vue'
import ConfigView from './views/ConfigView.vue'
import LogView from './views/LogView.vue'
import { useApp } from './stores/app'
import type { RuntimeLevel } from './api/types'

const { activeTab, setTab, runtimeItems } = useApp()

const views = {
  control: ControlView,
  device: DeviceView,
  config: ConfigView,
  log: LogView,
}

const currentView = computed(() => views[activeTab.value])

const statusLevel = computed<RuntimeLevel>(() => {
  if (runtimeItems.value.some((item) => item.level === 'error')) {
    return 'error'
  }
  if (runtimeItems.value.some((item) => item.level === 'warn')) {
    return 'warn'
  }
  return 'ok'
})

const statusText = computed(() => {
  if (statusLevel.value === 'error') {
    return '异常'
  }
  if (statusLevel.value === 'warn') {
    return '需检查'
  }
  return '已连接'
})
</script>

<template>
  <AppShell
    :active-tab="activeTab"
    :status-level="statusLevel"
    :status-text="statusText"
    @update:active-tab="setTab"
  >
    <KeepAlive>
      <component :is="currentView" />
    </KeepAlive>
  </AppShell>
  <ToastHost />
</template>
