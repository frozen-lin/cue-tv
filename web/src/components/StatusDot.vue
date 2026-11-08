<script setup lang="ts">
import { computed } from 'vue'
import type { RuntimeLevel } from '../api/types'

const props = defineProps<{
  level: RuntimeLevel
}>()

const color = computed(
  () =>
    ({
      ok: 'bg-accent',
      warn: 'bg-warning',
      error: 'bg-negative',
      info: 'bg-faint',
    })[props.level],
)
</script>

<template>
  <span
    class="inline-block size-1.5 shrink-0 rounded-full"
    :class="color"
    aria-hidden="true"
  />
</template>
