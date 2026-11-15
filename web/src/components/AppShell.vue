<script setup lang="ts">
import { computed } from 'vue'
import type { RuntimeLevel, TabId } from '../api/types'
import type { ConnectionPhase } from '../api/ws'
import { REPAIR_AFTER_RETRIES } from '../stores/connection/state'
import BottomTabs from './BottomTabs.vue'
import BrandMark from './BrandMark.vue'
import StatusDot from './StatusDot.vue'

const props = defineProps<{
  activeTab: TabId
  statusLevel: RuntimeLevel
  statusText: string
  connectionPhase: ConnectionPhase
  connectionMessage: string
  retryCount: number
}>()

/** 长时间重连失败或会话失效时，回到原生配对面板才有意义。 */
const needRepair = computed(
  () => props.connectionPhase === 'auth-error' ||
    (props.connectionPhase === 'reconnecting' && props.retryCount >= REPAIR_AFTER_RETRIES),
)

defineEmits<{
  'update:activeTab': [tab: TabId]
  reconnect: []
}>()
</script>

<template>
  <div class="min-h-dvh bg-ground">
    <header class="sticky top-0 z-20 border-b border-line bg-ground">
      <div class="mx-auto flex h-12 max-w-[480px] items-center justify-between gap-3 px-4">
        <div class="flex items-center gap-2.5">
          <BrandMark class="size-6 shrink-0 text-accent" />
          <div class="leading-tight">
            <p class="text-[16px] font-semibold">Cue</p>
            <p class="text-[12px] text-faint">手机遥控 · 局域网</p>
          </div>
        </div>
        <div class="flex items-center gap-1.5 text-[12px] text-muted">
          <StatusDot :level="statusLevel" />
          <span>{{ statusText }}</span>
        </div>
      </div>
    </header>

    <div
      v-if="connectionPhase !== 'connected'"
      class="border-b border-line bg-warning-tint"
      role="status"
      aria-live="polite"
    >
      <div class="mx-auto flex max-w-[480px] items-center gap-3 px-4 py-2">
        <p
          class="flex-1 text-[14px]"
          :class="connectionPhase === 'auth-error' ? 'text-negative' : 'text-warning'"
        >
          {{ connectionMessage }}
        </p>
        <button
          type="button"
          class="shrink-0 rounded-control border border-control px-3 py-1 text-[13px] text-muted hover:text-ink"
          @click="$emit('reconnect')"
        >
          {{ needRepair ? '重新配对' : '重新连接' }}
        </button>
      </div>
    </div>

    <main
      class="mx-auto w-full max-w-[480px] px-4 pt-4 pb-[calc(80px+env(safe-area-inset-bottom))]"
    >
      <slot />
    </main>

    <BottomTabs
      :model-value="activeTab"
      @update:model-value="$emit('update:activeTab', $event)"
    />
  </div>
</template>
