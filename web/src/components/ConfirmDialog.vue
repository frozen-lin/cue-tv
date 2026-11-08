<script setup lang="ts">
withDefaults(
  defineProps<{
    open: boolean
    title: string
    message: string
    confirmLabel?: string
    cancelLabel?: string
    danger?: boolean
    busy?: boolean
  }>(),
  {
    confirmLabel: '确认',
    cancelLabel: '取消',
    danger: false,
    busy: false,
  },
)

defineEmits<{
  confirm: []
  cancel: []
}>()
</script>

<template>
  <Teleport to="body">
    <Transition name="fade">
      <div
        v-if="open"
        class="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-6"
        @click.self="$emit('cancel')"
      >
        <div
          class="w-full max-w-[340px] rounded-card bg-surface p-5"
          role="alertdialog"
          aria-modal="true"
          :aria-label="title"
        >
          <h2 class="text-[16px] font-semibold">{{ title }}</h2>
          <p class="mt-2 text-[14px] leading-relaxed text-muted">{{ message }}</p>
          <div class="mt-5 flex justify-end gap-2">
            <button
              type="button"
              class="h-10 rounded-control border border-control px-4 text-[14px] text-muted hover:text-ink disabled:opacity-40"
              :disabled="busy"
              @click="$emit('cancel')"
            >
              {{ cancelLabel }}
            </button>
            <button
              type="button"
              class="h-10 rounded-control px-4 text-[14px] font-medium disabled:opacity-40"
              :class="danger ? 'bg-negative text-ink' : 'bg-ink text-ground'"
              :disabled="busy"
              @click="$emit('confirm')"
            >
              {{ busy ? '处理中…' : confirmLabel }}
            </button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>
