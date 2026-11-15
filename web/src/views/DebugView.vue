<script setup lang="ts">
import { computed } from 'vue'
import { Activity, Camera, ChevronLeft, Eye, ListTree, Play } from 'lucide-vue-next'
import { useApp } from '../stores/app'
import type { UiNodeDto } from '../api/protocol'

defineEmits<{
  back: []
}>()

const {
  capabilities,
  canControlDevice,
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
  <div class="fixed inset-0 z-40 flex h-dvh flex-col bg-ground">
    <header class="shrink-0 border-b border-line">
      <div class="mx-auto flex h-12 max-w-[480px] items-center gap-2 px-2">
        <button
          type="button"
          class="flex size-10 items-center justify-center rounded-full text-muted hover:text-ink"
          aria-label="返回"
          @click="$emit('back')"
        >
          <ChevronLeft :size="20" :stroke-width="1.8" aria-hidden="true" />
        </button>
        <h1 class="text-[16px] font-semibold">调试</h1>
      </div>
    </header>

    <main class="min-h-0 flex-1 overflow-y-auto">
      <div class="mx-auto w-full max-w-[480px] px-4 pt-4 pb-8">
        <section class="rounded-card bg-surface p-4">
          <h2 class="text-[16px] font-semibold">诊断</h2>
          <div class="mt-3 grid grid-cols-2 gap-2">
            <button
              v-for="item in diagnostics"
              :key="item.id"
              type="button"
              class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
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
          <p v-if="mediaText" class="mt-2 text-[14px] text-muted">{{ mediaText }}</p>
          <p v-else class="mt-2 text-[12px] text-faint">尚未读取媒体状态。</p>
        </section>

        <section class="mt-4 rounded-card bg-surface p-4">
          <h2 class="text-[16px] font-semibold">截图</h2>
          <template v-if="screenshot">
            <p class="mt-2 text-[12px] text-faint">{{ screenshotNote }}</p>
            <img
              v-if="screenshotSrc"
              :src="screenshotSrc"
              alt="电视截图"
              class="mt-3 w-full rounded-[12px] border border-control"
            />
          </template>
          <p v-else class="mt-2 text-[12px] text-faint">尚未获取截图。</p>
        </section>

        <section class="mt-4 rounded-card bg-surface p-4">
          <div class="flex items-center justify-between gap-3">
            <h2 class="text-[16px] font-semibold">界面节点</h2>
            <span v-if="observation" class="text-[12px] tabular-nums text-faint">
              {{ observation.nodes.length }} 个节点
            </span>
          </div>

          <p v-if="observation?.error" class="mt-2 whitespace-pre-line text-[14px] text-negative">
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
                  <p class="truncate text-[14px] text-ink">{{ nodeLabel(node) }}</p>
                  <p class="mt-0.5 break-all text-[12px] tabular-nums text-faint">
                    {{ nodeMeta(node) }}
                  </p>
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
          <p v-else-if="observation" class="mt-2 text-[12px] text-faint">
            当前界面没有可读节点。
          </p>
          <p v-else class="mt-2 text-[12px] text-faint">尚未读取界面节点。</p>

          <p v-if="observation?.truncated" class="mt-2 text-[12px] text-faint">
            节点过多，已截断显示。
          </p>
        </section>
      </div>
    </main>
  </div>
</template>
