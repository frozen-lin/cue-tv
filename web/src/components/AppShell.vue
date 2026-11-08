<script setup lang="ts">
import type { RuntimeLevel, TabId } from '../api/types'
import type { ConnectionPhase } from '../api/ws'
import BottomTabs from './BottomTabs.vue'
import BrandMark from './BrandMark.vue'
import StatusDot from './StatusDot.vue'

defineProps<{
  activeTab: TabId
  statusLevel: RuntimeLevel
  statusText: string
  connectionPhase: ConnectionPhase
  connectionMessage: string
}>()

defineEmits<{
  'update:activeTab': [tab: TabId]
}>()
</script>

<template>
  <div class="min-h-dvh bg-ground">
    <header class="sticky top-0 z-20 border-b border-line bg-ground">
      <div class="mx-auto flex h-12 max-w-[480px] items-center justify-between gap-3 px-4">
        <div class="flex items-center gap-2.5">
          <BrandMark class="size-6 shrink-0 text-accent" />
          <div class="leading-tight">
            <p class="text-[15px] font-semibold">ohMyTV</p>
            <p class="text-[12px] text-faint">手机遥控 · 局域网</p>
          </div>
        </div>
        <div class="flex items-center gap-1.5 text-[13px] text-muted">
          <StatusDot :level="statusLevel" />
          <span>{{ statusText }}</span>
        </div>
      </div>
    </header>

    <div
      v-if="connectionPhase !== 'connected'"
      class="border-b border-line bg-[#1a1510]"
      role="status"
      aria-live="polite"
    >
      <p
        class="mx-auto max-w-[480px] px-4 py-2 text-[13px]"
        :class="connectionPhase === 'auth-error' ? 'text-negative' : 'text-warning'"
      >
        {{ connectionMessage }}
      </p>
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
