<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useApp } from '../stores/app'
import { useToast } from '../stores/toast'

const {
  installedPlugins,
  defaultAppId,
  defaultAppWarning,
  candidateNotice,
  defaultAppSaving,
  defaultAppError,
  pluginLoading,
  saveSelectedDefaultApp,
  refreshPluginStatus,
} = useApp()
const toast = useToast()

const selected = ref(defaultAppId.value ?? '')

// 电视端是默认应用的唯一来源：刷新或另一部手机改过后，下拉要跟着变。
watch(defaultAppId, (id) => {
  selected.value = id ?? ''
})

const canSave = computed(
  () => Boolean(selected.value) && selected.value !== defaultAppId.value && !defaultAppSaving.value,
)

async function submit() {
  if (!canSave.value) {
    return
  }
  try {
    await saveSelectedDefaultApp(selected.value)
    await refreshPluginStatus()
    toast.show('已保存默认应用')
  } catch {
    // 错误文案由仓库记录并在页面上展示，这里不重复弹提示。
  }
}
</script>

<template>
  <section class="mt-6 rounded-card bg-surface p-4">
    <div>
      <h2 class="text-[16px] font-semibold">默认播放应用</h2>
      <p class="mt-1 text-[12px] text-faint">未指定应用时，语音任务使用该应用</p>
    </div>

    <div class="mt-3 flex items-center gap-2">
      <select
        v-model="selected"
        aria-label="默认播放应用"
        :disabled="pluginLoading || installedPlugins.length === 0"
        class="h-10 min-w-0 flex-1 rounded-control border border-control bg-transparent px-3 text-[14px] text-ink focus:outline-none disabled:opacity-40"
      >
        <option
          v-for="plugin in installedPlugins"
          :key="plugin.id"
          :value="plugin.id"
        >
          {{ plugin.displayName }}
        </option>
      </select>
      <button
        type="button"
        class="h-10 shrink-0 rounded-control bg-ink px-4 text-[14px] font-medium text-ground disabled:opacity-40"
        :disabled="!canSave"
        @click="submit"
      >
        {{ defaultAppSaving ? '保存中…' : '保存默认应用' }}
      </button>
    </div>

    <p class="mt-2 text-[12px] text-faint">
      只列出已安装且具备确定性起播编排的应用；其他应用仍可在语音任务中显式指定。
    </p>
    <p v-if="candidateNotice" class="mt-1 text-[12px] text-faint">
      {{ candidateNotice }}
    </p>
    <p v-if="installedPlugins.length === 0" class="mt-2 text-[12px] text-faint">
      电视上还没有检测到可播放的应用
    </p>
    <p v-if="defaultAppWarning" class="mt-2 text-[12px] text-negative">
      {{ defaultAppWarning }}
    </p>
    <p v-if="defaultAppError" class="mt-2 text-[12px] text-negative">
      {{ defaultAppError }}
    </p>
  </section>
</template>
