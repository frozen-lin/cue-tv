<script setup lang="ts">
import { computed } from 'vue'
import {
  Accessibility,
  Activity,
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  Camera,
  Circle,
  CornerDownLeft,
  Eye,
  Home,
  ListTree,
  Pause,
  Play,
  RefreshCw,
  VolumeX,
  Volume2,
} from 'lucide-vue-next'
import StatusDot from '../components/StatusDot.vue'
import { useApp } from '../stores/app'
import { formatRelative } from '../lib/time'
import type { UiNodeDto } from '../api/protocol'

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
  screenshot,
  observation,
  mediaText,
  deviceAction,
  tapNode,
} = useApp()

const diagnostics = [
  { id: 'launch', label: '启动目标应用', icon: Play, capability: 'launchApp' },
  { id: 'observe', label: '读取界面', icon: Eye, capability: 'observe' },
  { id: 'screenshot', label: '截图', icon: Camera, capability: 'screenshot' },
  { id: 'dump', label: 'UI dump', icon: ListTree, capability: 'dumpUi' },
  { id: 'media', label: '媒体状态', icon: Activity, capability: 'mediaState' },
] as const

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

const screenshotSrc = computed(() => {
  const shot = screenshot.value
  if (!shot?.dataBase64) {
    return ''
  }
  return `data:${shot.mimeType || 'image/png'};base64,${shot.dataBase64}`
})

const screenshotNote = computed(() => {
  const shot = screenshot.value
  if (!shot) {
    return ''
  }
  if (shot.error) {
    return `截图失败：${shot.error}`
  }
  if (!shot.dataBase64) {
    return '没有获取到截图'
  }
  return shot.isBlack
    ? '截图已获取；当前画面可能黑屏，常见于 Surface 渲染的视频源'
    : '截图已获取'
})

function refreshAll() {
  void refreshRuntimeStatus()
  refreshDeviceStatus()
}

function nodeLabel(node: UiNodeDto): string {
  return node.text || node.contentDescription || node.className || '(无文本)'
}

function nodeMeta(node: UiNodeDto): string {
  const parts: string[] = []
  if (node.resourceId) parts.push(node.resourceId)
  if (node.className) parts.push(node.className)
  parts.push(
    `[${node.bounds.left},${node.bounds.top}][${node.bounds.right},${node.bounds.bottom}]`,
  )
  parts.push(`id=${node.nodeId}`)
  if (node.focused) parts.push('已聚焦')
  return parts.join(' · ')
}

function nodeIndent(node: UiNodeDto): string {
  return `${Math.min(node.depth, 12) * 14 + 10}px`
}
</script>

<template>
  <div>
    <div class="mb-4">
      <h1 class="text-[20px] font-semibold">设备</h1>
      <p class="mt-1 text-[14px] text-faint">查看状态，直接控制电视</p>
    </div>

    <p
      v-if="!connected"
      class="mb-3 rounded-card bg-[#1a1510] px-4 py-3 text-[13px] text-warning"
    >
      连接断开，设备状态和控制暂不可用。请等待自动重连。
    </p>

    <section class="rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">运行状态</h2>
        <button
          type="button"
          class="flex h-9 items-center gap-1.5 rounded-control border border-control px-3 text-[13px] text-muted hover:text-ink disabled:opacity-40"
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

      <div v-if="runtimeLoading && !runtimeItems.length" class="mt-3 flex items-center gap-2 text-[13px] text-faint">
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

      <p v-else class="mt-3 text-[13px] text-faint">
        尚未读取到状态，连接建立后会自动刷新。
      </p>

      <p v-if="runtimeError" class="mt-2 whitespace-pre-line text-[13px] text-negative">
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
      <p class="mt-2 text-[13px] text-faint">
        电视重启后无障碍可能被系统关闭。点击下方按钮重新启用，优先直接写入安全设置，未授权时回退 Shizuku。
      </p>
      <button
        type="button"
        class="mt-3 flex h-11 w-full items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
        :disabled="!connected"
        @click="requestAccessibilityEnable"
      >
        <Accessibility :size="14" :stroke-width="1.8" aria-hidden="true" />
        {{ accessibilityEnabled ? '重新启用无障碍' : '一键开启无障碍' }}
      </button>
      <p
        v-if="accessibilityNotice"
        class="mt-2 whitespace-pre-line text-[13px]"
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
      <p class="mt-2 text-[13px] text-faint">
        安装手机 App 后可用麦克风按钮语音输入；未安装时用输入法语音键。
      </p>
      <a
        href="/app.apk"
        download="ohmytv-phone.apk"
        class="mt-3 flex h-11 items-center justify-center rounded-control border border-control text-[13px] text-muted hover:text-ink"
      >
        下载手机 App
      </a>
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

      <p v-if="deviceStatus" class="mt-2 text-[13px] text-muted">
        {{ channelLabel }}{{ deviceStatus.message ? `：${deviceStatus.message}` : '' }}
      </p>
      <p v-else class="mt-2 text-[13px] text-faint">尚未读取控制通道状态。</p>

      <p v-if="shizukuLabel" class="mt-1 text-[13px] text-faint">
        Shizuku 状态：{{ shizukuLabel }}
      </p>
      <p v-if="capabilityNames.length" class="mt-1 text-[13px] text-faint">
        当前能力：{{ capabilityNames.join('、') }}
      </p>
      <p v-if="deviceStatus?.activationHint" class="mt-2 whitespace-pre-line text-[13px] text-warning">
        {{ deviceStatus.activationHint }}
      </p>
      <p v-if="agentRunning" class="mt-2 text-[13px] text-warning">
        Agent 任务进行中，设备控制暂时禁用。
      </p>

      <p
        v-if="actionNotice"
        class="mt-2 text-[13px]"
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
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('back')"
        >
          <CornerDownLeft :size="14" :stroke-width="1.8" aria-hidden="true" />
          返回
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('home')"
        >
          <Home :size="14" :stroke-width="1.8" aria-hidden="true" />
          主页
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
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
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('volup')"
        >
          <Volume2 :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量加
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities.pressKey"
          @click="deviceAction('voldown')"
        >
          <VolumeX :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量减
        </button>
      </div>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">诊断</h2>
      <div class="mt-3 grid grid-cols-2 gap-2">
        <button
          v-for="item in diagnostics"
          :key="item.id"
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || !capabilities[item.capability]"
          @click="deviceAction(item.id)"
        >
          <component :is="item.icon" :size="14" :stroke-width="1.8" aria-hidden="true" />
          {{ item.label }}
        </button>
      </div>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">媒体状态</h2>
      <p v-if="mediaText" class="mt-2 text-[13px] text-muted">{{ mediaText }}</p>
      <p v-else class="mt-2 text-[13px] text-faint">尚未读取媒体状态。</p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">截图</h2>
      <template v-if="screenshot">
        <p class="mt-2 text-[13px] text-faint">{{ screenshotNote }}</p>
        <img
          v-if="screenshotSrc"
          :src="screenshotSrc"
          alt="电视截图"
          class="mt-3 w-full rounded-[12px] border border-control"
        />
      </template>
      <p v-else class="mt-2 text-[13px] text-faint">尚未获取截图。</p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">界面节点</h2>
        <span v-if="observation" class="text-[12px] text-faint">
          {{ observation.nodes.length }} 个节点
        </span>
      </div>

      <p v-if="observation?.error" class="mt-2 whitespace-pre-line text-[13px] text-negative">
        {{ observation.error }}
      </p>
      <ul v-else-if="observation?.nodes.length" class="mt-3 max-h-[360px] overflow-y-auto">
        <li
          v-for="node in observation.nodes"
          :key="node.nodeId"
          class="border-b border-rule py-2 last:border-b-0"
          :style="{ paddingLeft: nodeIndent(node) }"
        >
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <p class="truncate text-[13px] text-ink">{{ nodeLabel(node) }}</p>
              <p class="mt-0.5 break-all text-[11px] text-faint">{{ nodeMeta(node) }}</p>
            </div>
            <button
              v-if="node.clickable"
              type="button"
              class="shrink-0 rounded-control border border-control px-2 py-1 text-[12px] text-muted hover:text-ink disabled:opacity-40"
              :disabled="!canControlDevice || !capabilities.tap"
              @click="tapNode(node)"
            >
              点击
            </button>
          </div>
        </li>
      </ul>
      <p v-else-if="observation" class="mt-2 text-[13px] text-faint">
        当前界面没有可读节点。
      </p>
      <p v-else class="mt-2 text-[13px] text-faint">尚未读取界面节点。</p>

      <p v-if="observation?.truncated" class="mt-2 text-[12px] text-faint">
        节点过多，已截断显示。
      </p>
    </section>
  </div>
</template>
