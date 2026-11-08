<script setup lang="ts">
import { Check } from 'lucide-vue-next'

defineProps<{
  model: string
  selected: boolean
  recommended?: boolean
  local?: boolean
}>()

defineEmits<{
  select: []
}>()
</script>

<template>
  <button
    type="button"
    class="flex h-10 max-w-full items-center gap-1.5 rounded-control border px-3 text-[14px] transition-colors"
    :class="
      selected
        ? 'border-ink bg-ink text-ground'
        : 'border-control text-muted hover:border-muted hover:text-ink'
    "
    :aria-pressed="selected"
    @click="$emit('select')"
  >
    <Check v-if="selected" :size="14" :stroke-width="2.2" aria-hidden="true" />
    <span class="max-w-[200px] truncate">{{ model }}</span>
    <span
      v-if="recommended"
      class="shrink-0 rounded-control border px-1.5 py-0.5 text-[12px] leading-none"
      :class="selected ? 'border-ground/25 text-ground/70' : 'border-control text-faint'"
    >
      推荐
    </span>
    <span
      v-if="local"
      class="shrink-0 rounded-control border px-1.5 py-0.5 text-[12px] leading-none"
      :class="selected ? 'border-ground/25 text-ground/70' : 'border-control text-faint'"
    >
      本地
    </span>
  </button>
</template>
