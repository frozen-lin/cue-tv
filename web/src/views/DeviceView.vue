<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  Accessibility,
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  ChevronRight,
  Circle,
  CornerDownLeft,
  Home,
  LogOut,
  Pause,
  RefreshCw,
  VolumeX,
  Volume2,
} from 'lucide-vue-next'
import StatusDot from '../components/StatusDot.vue'
import DebugView from './DebugView.vue'
import { useApp } from '../stores/app'
import { usePairing } from '../stores/pairing'
import { formatRelative } from '../lib/time'

const {
  connected,
  runtimeItems,
  runtimeStatus,
  runtimeUpdatedAt,
  runtimeLoading,
  runtimeError,
  refreshRuntimeStatus,
  refreshDeviceStatus,
  requestAccessibilityEnable,
  accessibilityNotice,
  deviceStatus,
  deviceAvailable,
  capabilities,
  canControlDevice,
  agentRunning,
  actionNotice,
  deviceAction,
} = useApp()

const { clearLocalPairing } = usePairing()

const showDebug = ref(false)
const clearingPairing = ref(false)
const pairingNotice = ref('')

/** 清除本机 Cookie 后 App 会切到配对页，这里只负责提示失败。 */
async function clearPairing() {
  clearingPairing.value = true
  pairingNotice.value = ''
  try {
    await clearLocalPairing()
  } catch (cause) {
    pairingNotice.value = cause instanceof Error ? cause.message : '清除配对失败，请重试'
  } finally {
    clearingPairing.value = false
  }
}


const SHIZUKU_LABELS: Record<string, string> = {
  detecting: '检测中',
  not_installed: '未安装',
  not_running: '未运行',
  unauthorized: '未授权',
  ready: '可用',
  binder_dead: '连接已断开',
  unsupported: '系统不支持',
}

const channelLabel = computed(() => {
  const channel = deviceStatus.value?.channel
  if (channel === 'accessibility') {
    return '无障碍通道'
  }
  if (channel === 'shizuku') {
    return 'Shizuku 通道'
  }
  return '无可用通道'
})

const shizukuLabel = computed(() => {
  const state = deviceStatus.value?.shizukuState
  return state ? (SHIZUKU_LABELS[state] ?? state) : ''
})

const accessibilityEnabled = computed(
  () => runtimeStatus.value?.accessibilityEnabled ?? false,
)

const capabilityNames = computed(() => {
  const caps = capabilities.value
  const names: string[] = []
  if (caps.observe) names.push('读取界面')
  if (caps.pressKey) names.push('按键')
  if (caps.setText) names.push('文本输入')
  if (caps.screenshot) names.push('截图')
  if (caps.mediaState) names.push('媒体状态')
  if (caps.swipe) names.push('滑动')
  return names
})

function refreshAll() {
  void refreshRuntimeStatus()
  refreshDeviceStatus()
}
</script>

<template>
  <div>
    <div class="mb-4">
      <h1 class="text-[20px] font-semibold">设备</h1>
      <p class="mt-1 text-[14px] text-muted">查看状态，直接控制电视</p>
    </div>

    <p
      v-if="!connected"
      class="mb-3 rounded-card bg-warning-tint px-4 py-3 text-[14px] text-warning"
    >
      连接断开，设备状态和控制暂不可用。请等待自动重连。
    </p>

    <section class="rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">运行状态</h2>
        <button
          type="button"
          class="flex h-9 items-center gap-1.5 rounded-control border border-control px-3 text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="runtimeLoading || !connected"
          @click="refreshAll"
        >
          <RefreshCw
            :size="14"
            :stroke-width="1.8"
            :class="runtimeLoading ? 'animate-spin' : ''"
            aria-hidden="true"
          />
          重新检测
        </button>
      </div>

      <div v-if="runtimeLoading && !runtimeItems.length" class="mt-3 flex items-center gap-2 text-[12px] text-faint">
        <RefreshCw :size="14" :stroke-width="1.8" class="animate-spin" aria-hidden="true" />
        正在读取设备状态
      </div>

      <div
        v-else-if="runtimeItems.length"
        class="mt-3 grid grid-cols-2 gap-px overflow-hidden rounded-[12px] bg-line"
      >
        <div v-for="item in runtimeItems" :key="item.id" class="bg-surface p-3">
          <p class="text-[12px] text-faint">{{ item.label }}</p>
          <div class="mt-1 flex items-center gap-1.5">
            <StatusDot :level="item.level" />
            <span class="truncate text-[14px]">{{ item.value }}</span>
          </div>
        </div>
      </div>

      <p v-else class="mt-3 text-[12px] text-faint">
        尚未读取到状态，连接建立后会自动刷新。
      </p>

      <p v-if="runtimeError" class="mt-2 whitespace-pre-line text-[14px] text-negative">
        {{ runtimeError }}
      </p>
      <p v-else-if="runtimeUpdatedAt" class="mt-2 text-[12px] text-faint">
        更新于 {{ formatRelative(runtimeUpdatedAt) }}
      </p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">无障碍服务</h2>
        <span
          class="text-[12px]"
          :class="accessibilityEnabled ? 'text-positive' : 'text-negative'"
        >
          {{ accessibilityEnabled ? '已启用' : '未启用' }}
        </span>
      </div>
      <p class="mt-2 text-[14px] text-muted">
        电视重启后无障碍可能被系统关闭。点击下方按钮重新启用，优先直接写入安全设置，未授权时回退 Shizuku。
      </p>
      <button
        type="button"
        class="mt-3 flex h-11 w-full items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
        :disabled="!connected"
        @click="requestAccessibilityEnable"
      >
        <Accessibility :size="14" :stroke-width="1.8" aria-hidden="true" />
        {{ accessibilityEnabled ? '重新启用无障碍' : '一键开启无障碍' }}
      </button>
      <p
        v-if="accessibilityNotice"
        class="mt-2 whitespace-pre-line text-[14px]"
        :class="{
          'text-positive': accessibilityNotice.level === 'ok',
          'text-negative': accessibilityNotice.level === 'error',
          'text-warning': accessibilityNotice.level === 'warn',
          'text-faint': accessibilityNotice.level === 'info',
        }"
      >
        {{ accessibilityNotice.text }}
      </p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">手机 App</h2>
      <p class="mt-2 text-[14px] text-muted">
        安装手机 App 后可用麦克风按钮语音输入；未安装时用输入法语音键。
      </p>
      <a
        href="/app.apk"
        download="cue-phone.apk"
        class="mt-3 flex h-11 items-center justify-center rounded-control border border-control text-[14px] text-muted hover:text-ink"
      >
        下载手机 App
      </a>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">本机配对</h2>
      <p class="mt-2 text-[14px] text-muted">
        清除后本机需要重新扫描电视上的二维码。电视端的已配对设备不受影响，可在电视主页逐个移除。
      </p>
      <button
        type="button"
        class="mt-3 flex h-11 w-full items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-negative hover:text-ink disabled:opacity-40"
        :disabled="clearingPairing"
        @click="clearPairing"
      >
        <LogOut :size="14" :stroke-width="1.8" aria-hidden="true" />
        {{ clearingPairing ? '正在清除' : '清除本机配对' }}
      </button>
      <p v-if="pairingNotice" class="mt-2 text-[14px] text-negative">{{ pairingNotice }}</p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">控制通道</h2>
        <span
          class="text-[12px]"
          :class="deviceAvailable ? 'text-positive' : 'text-negative'"
        >
          {{ deviceAvailable ? '可用' : '不可用' }}
        </span>
      </div>

      <p v-if="deviceStatus" class="mt-2 text-[12px] text-muted">
        {{ channelLabel }}{{ deviceStatus.message ? `：${deviceStatus.message}` : '' }}
      </p>
      <p v-else class="mt-2 text-[12px] text-faint">尚未读取控制通道状态。</p>

      <p v-if="shizukuLabel" class="mt-1 text-[12px] text-faint">
        Shizuku 状态：{{ shizukuLabel }}
      </p>
      <p v-if="capabilityNames.length" class="mt-1 text-[12px] text-faint">
        当前能力：{{ capabilityNames.join('、') }}
      </p>
      <p v-if="deviceStatus?.activationHint" class="mt-2 whitespace-pre-line text-[14px] text-warning">
        {{ deviceStatus.activationHint }}
      </p>
      <p v-if="agentRunning" class="mt-2 text-[14px] text-warning">
        Agent 任务进行中，设备控制暂时禁用。
      </p>

      <p
        v-if="actionNotice"
        class="mt-2 text-[14px]"
        :class="{
          'text-positive': actionNotice.level === 'ok',
          'text-negative': actionNotice.level === 'error',
          'text-warning': actionNotice.level === 'warn',
          'text-faint': actionNotice.level === 'info',
        }"
      >
        {{ actionNotice.text }}
      </p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">遥控</h2>
        <span class="text-[12px] text-faint">点击即发送</span>
      </div>

      <div class="mx-auto mt-4 grid w-[204px] grid-cols-3 gap-2">
        <div />
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised disabled:opacity-40"
          aria-label="方向上"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('up')"
        >
          <ArrowUp :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <div />

        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised disabled:opacity-40"
          aria-label="方向左"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('left')"
        >
          <ArrowLeft :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-ink bg-ink text-ground disabled:opacity-40"
          aria-label="确认"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('center')"
        >
          <Circle :size="16" :stroke-width="2" aria-hidden="true" />
        </button>
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised disabled:opacity-40"
          aria-label="方向右"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('right')"
        >
          <ArrowRight :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>

        <div />
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised disabled:opacity-40"
          aria-label="方向下"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('down')"
        >
          <ArrowDown :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <div />
      </div>

      <div class="mt-4 grid grid-cols-3 gap-2">
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('back')"
        >
          <CornerDownLeft :size="14" :stroke-width="1.8" aria-hidden="true" />
          返回
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('home')"
        >
          <Home :size="14" :stroke-width="1.8" aria-hidden="true" />
          主页
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('playpause')"
        >
          <Pause :size="14" :stroke-width="1.8" aria-hidden="true" />
          暂停
        </button>
      </div>

      <div class="mt-2 grid grid-cols-2 gap-2">
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('volup')"
        >
          <Volume2 :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量加
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('voldown')"
        >
          <VolumeX :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量减
        </button>
      </div>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4 transition-colors hover:bg-hover">
      <button
        type="button"
        class="flex w-full items-center justify-between gap-3 text-left"
        aria-label="进入调试"
        @click="showDebug = true"
      >
        <span class="min-w-0">
          <h2 class="text-[16px] font-semibold">调试</h2>
          <span class="mt-1 block text-[12px] text-faint">诊断、媒体状态、截图、界面节点</span>
        </span>
        <ChevronRight :size="16" :stroke-width="1.6" class="shrink-0 text-faint" aria-hidden="true" />
      </button>
    </section>

    <DebugView v-if="showDebug" @back="showDebug = false" />
  </div>
</template>
