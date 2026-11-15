<script setup lang="ts">
import { computed } from 'vue'
import type { RuntimeLevel } from '../api/types'

const props = defineProps<{
  level: RuntimeLevel
}>()

const color = computed(
  () =>
    ({
      // ok 是状态语义（绿），不占用品牌 accent（蓝）；accent 只标记“活着的”内容
      ok: 'bg-positive',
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
