<script setup lang="ts">
import { ChevronLeft } from 'lucide-vue-next'
import ProviderCard from '../components/ProviderCard.vue'
import { providerPresets } from '../lib/providers'
import type { ProviderPreset } from '../api/types'

defineEmits<{
  back: []
  select: [preset: ProviderPreset]
}>()

const groups = [
  { id: 'domestic', label: '国内主流', hint: 'OpenAI 兼容端点，国内直连' },
  { id: 'local', label: '本地推理', hint: '局域网内运行，通常不需要 Key' },
  { id: 'custom', label: '自定义', hint: '预设之外的兼容端点' },
] as const

function presetsIn(group: string) {
  return providerPresets.filter((preset) => preset.group === group)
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
        <h1 class="text-[15px] font-semibold">选择厂商</h1>
      </div>
    </header>

    <main class="min-h-0 flex-1 overflow-y-auto">
      <div class="mx-auto w-full max-w-[480px] px-4 pt-4 pb-8">
        <p class="text-[13px] leading-relaxed text-faint">
          选一个预设，端点会自动填好；模型可以从厂商接口拉取。
        </p>

        <section v-for="group in groups" :key="group.id" class="mt-6">
          <div class="flex items-baseline justify-between gap-3">
            <h2 class="text-[14px] font-medium text-muted">{{ group.label }}</h2>
            <span class="max-w-[58%] text-right text-[12px] leading-tight text-faint">
              {{ group.hint }}
            </span>
          </div>
          <div class="mt-3 space-y-2">
            <ProviderCard
              v-for="preset in presetsIn(group.id)"
              :key="preset.id"
              :preset="preset"
              @select="$emit('select', preset)"
            />
          </div>
        </section>
      </div>
    </main>
  </div>
</template>
