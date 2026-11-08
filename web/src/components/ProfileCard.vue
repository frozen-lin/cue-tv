<script setup lang="ts">
import type { LlmProfile } from '../api/types'

defineProps<{
  profile: LlmProfile
  providerName: string
}>()

defineEmits<{
  activate: []
  edit: []
}>()
</script>

<template>
  <article class="rounded-card p-4" :class="profile.active ? 'bg-[#1a1a1a]' : 'bg-surface'">
    <button type="button" class="block w-full text-left" @click="$emit('activate')">
      <div class="flex items-start justify-between gap-3">
        <div class="min-w-0">
          <h3 class="truncate text-[15px] font-semibold">{{ profile.name }}</h3>
          <p class="mt-1 truncate text-[14px] text-muted">
            {{ providerName }} · {{ profile.model }}
          </p>
          <p class="mt-1 truncate text-[13px] text-faint">{{ profile.endpoint }}</p>
        </div>
        <span
          v-if="profile.active"
          class="mt-0.5 flex shrink-0 items-center gap-1 text-[12px] text-accent"
        >
          <span class="size-1.5 rounded-full bg-accent" aria-hidden="true" />
          生效中
        </span>
        <span v-else class="mt-0.5 shrink-0 text-[12px] text-faint">设为生效</span>
      </div>
    </button>
    <div class="mt-3 flex items-center justify-between gap-2 border-t border-rule pt-3">
      <span class="truncate text-[12px] text-faint">
        {{ profile.hasApiKey ? profile.maskedApiKey : '无 API Key' }}
      </span>
      <button
        type="button"
        class="shrink-0 text-[13px] text-muted hover:text-ink"
        @click="$emit('edit')"
      >
        编辑
      </button>
    </div>
  </article>
</template>
