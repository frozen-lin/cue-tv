<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import AppShell from './components/AppShell.vue'
import PairingView from './components/PairingView.vue'
import ToastHost from './components/ToastHost.vue'
import ControlView from './views/ControlView.vue'
import DeviceView from './views/DeviceView.vue'
import ConfigView from './views/ConfigView.vue'
import LogView from './views/LogView.vue'
import { useApp } from './stores/app'
import { usePairing } from './stores/pairing'
import type { RuntimeLevel } from './api/types'

const {
  activeTab,
  setTab,
  runtimeItems,
  phase,
  connectionMessage,
  retryCount,
  start,
  reconnectNow,
} = useApp()

const { active: pairingActive, openFromUrl } = usePairing()

onMounted(() => {
  // 二维码链接带 ?pair= 时先进配对页，配对成功后再建立连接。
  if (!openFromUrl()) {
    start()
  }
})

// 配对页关闭（配对成功）后建立连接；重复调用 start 不会建第二条连接。
watch(pairingActive, (isActive) => {
  if (!isActive) {
    start()
  }
})

const views = {
  control: ControlView,
  device: DeviceView,
  config: ConfigView,
  log: LogView,
}

const currentView = computed(() => views[activeTab.value])

const statusLevel = computed<RuntimeLevel>(() => {
  if (phase.value === 'auth-error') {
    return 'error'
  }
  if (phase.value !== 'connected') {
    return 'warn'
  }
  if (runtimeItems.value.some((item) => item.level === 'error')) {
    return 'error'
  }
  if (runtimeItems.value.some((item) => item.level === 'warn')) {
    return 'warn'
  }
  return 'ok'
})

const statusText = computed(() => {
  if (phase.value === 'connecting') {
    return '连接中'
  }
  if (phase.value === 'reconnecting') {
    return '重连中'
  }
  if (phase.value === 'auth-error') {
    return '需重新扫码'
  }
  if (phase.value !== 'connected') {
    return '未连接'
  }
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
  <PairingView v-if="pairingActive" />
  <AppShell
    v-else
    :active-tab="activeTab"
    :status-level="statusLevel"
    :status-text="statusText"
    :connection-phase="phase"
    :connection-message="connectionMessage"
    :retry-count="retryCount"
    @update:active-tab="setTab"
    @reconnect="reconnectNow"
  >
    <KeepAlive>
      <component :is="currentView" />
    </KeepAlive>
  </AppShell>
  <ToastHost />
</template>
