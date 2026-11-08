import { computed, ref } from 'vue'
import type { LlmProfile, ProfileDraft } from '../api/types'
import * as api from '../api/profiles'

const profiles = ref<LlmProfile[]>([])
const activeProfileId = ref<string | null>(null)
const loading = ref(false)
const loaded = ref(false)
const error = ref('')

function applyList(response: api.ProfileListDto) {
  const mapped = api.mapProfileList(response)
  profiles.value = mapped.profiles
  activeProfileId.value = mapped.activeProfileId
}

function messageOf(cause: unknown, fallback: string): string {
  return cause instanceof Error ? cause.message : fallback
}

/**
 * 配置档案仓库。
 *
 * 所有写操作都以服务端返回的完整列表为准，避免本地推断的生效档案
 * 与服务端不一致；读取失败时保留已有列表，界面不会丢数据。
 */
export function useProfiles() {
  const activeProfile = computed(
    () =>
      profiles.value.find((profile) => profile.id === activeProfileId.value) ??
      profiles.value.find((profile) => profile.active) ??
      null,
  )

  async function load(force = false) {
    if (loading.value || (loaded.value && !force)) {
      return
    }
    loading.value = true
    error.value = ''
    try {
      applyList(await api.listProfiles())
      loaded.value = true
    } catch (cause) {
      error.value = messageOf(cause, '读取配置失败')
    } finally {
      loading.value = false
    }
  }

  async function save(draft: ProfileDraft): Promise<LlmProfile> {
    error.value = ''
    applyList(await api.saveProfile(draft))
    loaded.value = true
    const saved =
      activeProfile.value ??
      profiles.value.find((profile) => profile.id === draft.id) ??
      null
    if (!saved) {
      throw new Error('保存成功，但未读取到档案')
    }
    return saved
  }

  async function activate(id: string) {
    error.value = ''
    applyList(await api.activateProfile(id))
  }

  async function remove(id: string) {
    error.value = ''
    applyList(await api.deleteProfile(id))
  }

  return {
    profiles,
    activeProfile,
    activeProfileId,
    loading,
    loaded,
    error,
    load,
    save,
    activate,
    remove,
  }
}
