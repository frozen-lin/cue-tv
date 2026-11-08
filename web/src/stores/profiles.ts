import { computed, ref } from 'vue'
import type { LlmProfile, ProfileDraft } from '../api/types'
import * as api from '../api/mock'

const profiles = ref<LlmProfile[]>([])
const loading = ref(false)
const loaded = ref(false)
const error = ref('')

export function useProfiles() {
  const activeProfile = computed(() => profiles.value.find((profile) => profile.active) ?? null)

  async function load() {
    if (loaded.value || loading.value) {
      return
    }
    loading.value = true
    error.value = ''
    try {
      profiles.value = await api.listProfiles()
      loaded.value = true
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '读取配置失败'
    } finally {
      loading.value = false
    }
  }

  async function save(draft: ProfileDraft) {
    const saved = await api.saveProfile(draft)
    profiles.value = profiles.value.map((profile) => ({ ...profile, active: false }))
    const existing = profiles.value.find((profile) => profile.id === saved.id)
    profiles.value = existing
      ? profiles.value.map((profile) => (profile.id === saved.id ? saved : profile))
      : [saved, ...profiles.value]
    return saved
  }

  async function activate(id: string) {
    await api.activateProfile(id)
    profiles.value = profiles.value.map((profile) => ({
      ...profile,
      active: profile.id === id,
    }))
  }

  async function remove(id: string) {
    await api.deleteProfile(id)
    const removed = profiles.value.find((profile) => profile.id === id)
    profiles.value = profiles.value.filter((profile) => profile.id !== id)
    if (removed?.active && profiles.value.length > 0) {
      profiles.value = profiles.value.map((profile, index) => ({
        ...profile,
        active: index === 0,
      }))
    }
  }

  return {
    profiles,
    activeProfile,
    loading,
    loaded,
    error,
    load,
    save,
    activate,
    remove,
  }
}
