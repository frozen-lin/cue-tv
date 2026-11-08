<script setup lang="ts">
import { Gamepad2, KeyRound, ScrollText, Tv } from 'lucide-vue-next'
import type { TabId } from '../api/types'

defineProps<{
  modelValue: TabId
}>()

defineEmits<{
  'update:modelValue': [tab: TabId]
}>()

const tabs = [
  { id: 'control', label: '控制', icon: Gamepad2 },
  { id: 'device', label: '设备', icon: Tv },
  { id: 'config', label: '配置', icon: KeyRound },
  { id: 'log', label: '日志', icon: ScrollText },
] as const
</script>

<template>
  <nav
    class="safe-bottom fixed inset-x-0 bottom-0 z-30 border-t border-line bg-ground"
    aria-label="主导航"
  >
    <div class="mx-auto grid max-w-[480px] grid-cols-4">
      <button
        v-for="tab in tabs"
        :key="tab.id"
        type="button"
        class="flex h-16 flex-col items-center justify-center gap-1 text-[12px] font-medium transition-colors"
        :class="modelValue === tab.id ? 'text-ink' : 'text-faint hover:text-muted'"
        :aria-current="modelValue === tab.id ? 'page' : undefined"
        @click="$emit('update:modelValue', tab.id)"
      >
        <component :is="tab.icon" :size="20" :stroke-width="1.6" aria-hidden="true" />
        <span>{{ tab.label }}</span>
      </button>
    </div>
  </nav>
</template>
