import { requestJson } from './http'
import type { Fetcher } from './status'
import { classifyPairingError } from '../lib/pairing'

/**
 * 与服务端 PairResponse 对齐。
 *
 * credential 只在配对成功时下发一次，网页不保存也不回传：设备凭据靠服务端
 * 下发的 HttpOnly Cookie 自动携带，落盘到 localStorage 反而会被页面脚本读到。
 */
export interface PairResponseDto {
  deviceId: string
  deviceName: string
  credential: string
}

/** 第二步配对：提交二维码令牌与设备名，服务端登记设备并下发长期 Cookie。 */
export async function submitPairing(
  token: string,
  deviceName: string,
  fetcher: Fetcher = fetch,
): Promise<PairResponseDto> {
  return requestJson<PairResponseDto>(fetcher, '/api/pair', {
    method: 'POST',
    body: { token, deviceName },
    responseError: '配对响应格式错误',
    errorMapper: classifyPairingError,
  })
}

/**
 * 清除本机 Cookie。
 *
 * Cookie 是 HttpOnly，页面脚本删不掉，只能请服务端下发清除指令；
 * 电视端的已配对设备不受影响，仍可在电视主页移除。
 */
export async function clearPairing(fetcher: Fetcher = fetch): Promise<void> {
  await requestJson<{ cleared: boolean }>(fetcher, '/api/pair/clear', {
    method: 'POST',
    responseError: '清除配对响应格式错误',
  })
}
