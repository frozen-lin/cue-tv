<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Plus } from 'lucide-vue-next'
import AsrSection from '../components/AsrSection.vue'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import DefaultAppSection from '../components/DefaultAppSection.vue'
import ProfileCard from '../components/ProfileCard.vue'
import ProviderGrid from './ProviderGrid.vue'
import ProfileEditView from './ProfileEditView.vue'
import { presetById } from '../lib/providers'
import { useProfiles } from '../stores/profiles'
import { useToast } from '../stores/toast'
import type { LlmProfile, ProviderPreset } from '../api/types'

const { profiles, activeProfile, loading, error, load, activate, remove } = useProfiles()
const toast = useToast()

const view = ref<'list' | 'providers' | 'edit'>('list')
const editingId = ref<string | null>(null)
const selectedPreset = ref<ProviderPreset | null>(null)
const deleting = ref<LlmProfile | null>(null)
const deletingBusy = ref(false)
const activatingId = ref<string | null>(null)

const otherProfiles = computed(() => profiles.value.filter((profile) => !profile.active))

onMounted(load)

function providerName(profile: LlmProfile) {
  return presetById(profile.providerId)?.name ?? '自定义端点'
}

function messageOf(cause: unknown, fallback: string) {
  return cause instanceof Error ? cause.message : fallback
}

function openNew() {
  selectedPreset.value = null
  editingId.value = null
  view.value = 'providers'
}

function choosePreset(preset: ProviderPreset) {
  selectedPreset.value = preset
  editingId.value = null
  view.value = 'edit'
}

function openEdit(profile: LlmProfile) {
  selectedPreset.value = presetById(profile.providerId)
  editingId.value = profile.id
  view.value = 'edit'
}

function closeEdit() {
  view.value = 'list'
  selectedPreset.value = null
  editingId.value = null
}

async function handleActivate(profile: LlmProfile) {
  if (profile.active || activatingId.value) {
    return
  }
  activatingId.value = profile.id
  try {
    await activate(profile.id)
    toast.show(`已切换到「${profile.name}」`)
  } catch (cause) {
    error.value = messageOf(cause, '切换档案失败，请重试')
  } finally {
    activatingId.value = null
  }
}

function handleSaved(profile: LlmProfile) {
  closeEdit()
  toast.show(`已保存并启用「${profile.name}」`)
}

function requestDelete(profile: LlmProfile) {
  deleting.value = profile
}

async function confirmDelete() {
  if (!deleting.value || deletingBusy.value) {
    return
  }
  const name = deleting.value.name
  deletingBusy.value = true
  try {
    await remove(deleting.value.id)
    deleting.value = null
    closeEdit()
    toast.show(`已删除「${name}」`)
  } catch (cause) {
    // 关闭遮罩后再提示，确保 toast 可见。
    deleting.value = null
    toast.show(messageOf(cause, '删除档案失败，请重试'))
  } finally {
    deletingBusy.value = false
  }
}
</script>

<template>
  <div>
    <div class="flex items-start justify-between gap-3">
      <div>
        <h1 class="text-[20px] font-semibold">模型配置</h1>
        <p class="mt-1 text-[14px] text-muted">Agent 当前使用的模型档案</p>
      </div>
      <button
        v-if="!loading && profiles.length"
        type="button"
        class="flex h-10 shrink-0 items-center gap-1.5 rounded-control bg-ink px-4 text-[14px] font-medium text-ground"
        @click="openNew"
      >
        <Plus :size="15" :stroke-width="2" aria-hidden="true" />
        新增档案
      </button>
    </div>

    <div
      v-if="error"
      class="mt-4 flex items-start justify-between gap-3 rounded-card bg-negative-tint px-3 py-2 text-[14px] text-negative"
    >
      <span>{{ error }}</span>
      <button
        type="button"
        class="shrink-0 underline decoration-negative/50 underline-offset-2"
        @click="load(true)"
      >
        重试
      </button>
    </div>

    <p v-if="loading" class="mt-4 text-[12px] text-faint">正在读取配置…</p>

    <section v-else-if="activeProfile" class="mt-4 rounded-card bg-active p-4">
      <div class="flex items-center gap-2">
        <span class="size-1.5 rounded-full bg-accent" aria-hidden="true" />
        <span class="text-[12px] text-accent">当前生效</span>
      </div>
      <h2 class="mt-1 text-[16px] font-semibold">{{ activeProfile.name }}</h2>
      <p class="mt-1 text-[14px] text-muted">
        {{ providerName(activeProfile) }} · {{ activeProfile.model }}
      </p>
      <p class="mt-1 truncate text-[12px] text-faint">{{ activeProfile.endpoint }}</p>
      <div class="mt-3 flex items-center justify-between gap-2 border-t border-rule pt-3">
        <span class="truncate text-[12px] text-faint">
          {{ activeProfile.hasApiKey ? activeProfile.maskedApiKey : '无 API Key' }}
        </span>
        <button
          type="button"
          class="shrink-0 text-[14px] text-muted hover:text-ink"
          @click="openEdit(activeProfile)"
        >
          编辑
        </button>
      </div>
    </section>

    <section
      v-else-if="!error"
      class="mt-4 rounded-card border border-dashed border-control p-5 text-center"
    >
      <p class="text-[14px] text-muted">还没有配置档案</p>
      <p class="mt-1 text-[12px] text-faint">选一个厂商，填 Key，再选模型</p>
      <button
        type="button"
        class="mt-3 h-10 rounded-control bg-ink px-4 text-[14px] font-medium text-ground"
        @click="openNew"
      >
        新增档案
      </button>
    </section>

    <template v-if="otherProfiles.length">
      <div class="mt-6 flex items-center justify-between">
        <h2 class="text-[14px] font-medium text-muted">其他档案</h2>
        <span class="text-[12px] tabular-nums text-faint">{{ otherProfiles.length }} 份</span>
      </div>
      <div class="mt-3 space-y-2">
        <ProfileCard
          v-for="profile in otherProfiles"
          :key="profile.id"
          :profile="profile"
          :provider-name="providerName(profile)"
          @activate="handleActivate(profile)"
          @edit="openEdit(profile)"
        />
      </div>
    </template>

    <DefaultAppSection />

    <AsrSection />

    <ProviderGrid
      v-if="view === 'providers'"
      @back="view = 'list'"
      @select="choosePreset"
    />

    <ProfileEditView
      v-if="view === 'edit'"
      :preset="selectedPreset"
      :profile-id="editingId"
      @back="closeEdit"
      @saved="handleSaved"
      @delete="requestDelete"
    />

    <ConfirmDialog
      :open="Boolean(deleting)"
      title="删除配置档案"
      :message="`删除「${deleting?.name ?? ''}」后无法恢复。如果它正在生效，会自动切换到下一份档案。`"
      confirm-label="删除"
      :busy="deletingBusy"
      danger
      @confirm="confirmDelete"
      @cancel="deleting = null"
    />
  </div>
</template>
