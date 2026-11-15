/**
 * 供原生手机 App 注入语音识别结果的桥。
 *
 * 原生 App 的 WebView 通过 evaluateJavascript 调用：
 * - window.cueSendInput(text)：识别后直接发送；
 * - window.cueSetInput(text)：仅填入输入框（旧网页或需要先编辑时）。
 * 这里把它们转成自定义事件交给控制页，避免与具体组件实例耦合。
 * 未安装 App 时这些函数不会被调用，网页行为不变。
 */

export const SET_INPUT_EVENT = 'cue:set-input'
export const SEND_INPUT_EVENT = 'cue:send-input'

/** 桥接所需的宿主能力，浏览器里就是 window。 */
export interface VoiceBridgeHost {
  cueSetInput?: (text: string) => void
  cueSendInput?: (text: string) => void
  dispatchEvent: (event: Event) => boolean
}

export function installVoiceBridge(
  host: VoiceBridgeHost = window as unknown as VoiceBridgeHost,
): void {
  // 旧版网页只注册过旧钩子名时，这里补上新版钩子；已存在实现则不覆盖。
  if (typeof host.cueSetInput !== 'function') {
    host.cueSetInput = (text: string) => {
      const value = typeof text === 'string' ? text.trim() : ''
      if (!value) {
        return
      }
      host.dispatchEvent(new CustomEvent<string>(SET_INPUT_EVENT, { detail: value }))
    }
  }
  if (typeof host.cueSendInput !== 'function') {
    host.cueSendInput = (text: string) => {
      const value = typeof text === 'string' ? text.trim() : ''
      if (!value) {
        return
      }
      host.dispatchEvent(new CustomEvent<string>(SEND_INPUT_EVENT, { detail: value }))
    }
  }
}
