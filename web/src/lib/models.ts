const NON_CHAT_PATTERN =
  /(embed|embedding|bge|m3e|rerank|whisper|tts|speech|audio|image|dall-e|stable-diffusion|moderation|realtime|transcribe|ocr|vision-ocr)/i

export function isChatModel(id: string): boolean {
  return !NON_CHAT_PATTERN.test(id)
}

export function filterModels(models: string[], showAll: boolean): string[] {
  const list = showAll ? models : models.filter(isChatModel)
  return [...list].sort((a, b) => a.localeCompare(b))
}

export function isLocalEndpoint(endpoint: string): boolean {
  try {
    const host = new URL(endpoint).hostname.toLowerCase().replace(/^\[|\]$/g, '')
    if (host === 'localhost' || host.endsWith('.local')) {
      return true
    }
    if (host === '::1' || host === '0:0:0:0:0:0:0:1' || host.startsWith('fe80:')) {
      return true
    }
    return isPrivateIpv4(host)
  } catch {
    return false
  }
}

function isPrivateIpv4(host: string): boolean {
  const parts = host.split('.').map(Number)
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
    return false
  }
  const [first, second] = parts
  return (
    first === 10 ||
    first === 127 ||
    (first === 172 && second >= 16 && second <= 31) ||
    (first === 192 && second === 168)
  )
}

export function endpointHost(endpoint: string): string {
  try {
    return new URL(endpoint).host
  } catch {
    return endpoint.replace(/^https?:\/\//, '').split('/')[0] || endpoint
  }
}

export function endpointAuthority(endpoint: string): string | null {
  try {
    const url = new URL(endpoint)
    return `${url.protocol}//${url.host}`
  } catch {
    return null
  }
}

export function isValidEndpoint(endpoint: string): boolean {
  try {
    const url = new URL(endpoint)
    return (
      (url.protocol === 'http:' || url.protocol === 'https:') &&
      Boolean(url.hostname) &&
      !url.username &&
      !url.password &&
      !url.search &&
      !url.hash
    )
  } catch {
    return false
  }
}

/** 公网 HTTP 端点会被服务端拒绝；本地或局域网 HTTP 允许。 */
export function isPublicHttpEndpoint(endpoint: string): boolean {
  try {
    return new URL(endpoint).protocol === 'http:' && !isLocalEndpoint(endpoint)
  } catch {
    return false
  }
}
