<script setup lang="ts">
import { ChevronRight } from 'lucide-vue-next'
import type { ProviderPreset } from '../api/types'
import { endpointHost } from '../lib/models'

defineProps<{
  preset: ProviderPreset
}>()

defineEmits<{
  select: []
}>()
</script>

<template>
  <button
    type="button"
    class="flex w-full items-center gap-3 rounded-card bg-surface p-4 text-left transition-colors hover:bg-[#181818]"
    @click="$emit('select')"
  >
    <div class="min-w-0 flex-1">
      <div class="flex items-center gap-2">
        <span class="text-[15px] font-semibold">{{ preset.name }}</span>
        <span
          v-if="preset.local"
          class="shrink-0 rounded-control border border-control px-1.5 py-0.5 text-[12px] leading-none text-faint"
        >
          本地
        </span>
      </div>
      <p class="mt-1 truncate text-[13px] text-faint">
        {{ preset.endpoint ? endpointHost(preset.endpoint) : '手动填写端点' }}
      </p>
      <p v-if="preset.recommendedModel" class="mt-1 truncate text-[13px] text-muted">
        推荐 {{ preset.recommendedModel }}
      </p>
    </div>
    <ChevronRight :size="16" :stroke-width="1.6" class="shrink-0 text-faint" aria-hidden="true" />
  </button>
</template>
