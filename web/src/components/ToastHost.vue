<script setup lang="ts">
import { useToast } from '../stores/toast'

const { message } = useToast()
</script>

<template>
  <Transition name="fade">
    <div
      v-if="message"
      class="fixed inset-x-0 bottom-[calc(76px+env(safe-area-inset-bottom))] z-40 flex justify-center px-4"
      role="status"
      aria-live="polite"
    >
      <p class="rounded-control border border-control bg-raised px-4 py-2 text-[14px] text-ink">
        {{ message }}
      </p>
    </div>
  </Transition>
</template>
