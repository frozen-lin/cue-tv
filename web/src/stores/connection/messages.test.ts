import { beforeEach, describe, expect, it } from 'vitest'
import { handleServerMessage } from './messages'
import { task } from './state'

describe('task_status 携带发起设备名', () => {
  beforeEach(() => {
    task.value = null
  })

  it('其他设备发起的任务在状态里带上设备名', () => {
    handleServerMessage({
      type: 'task_status',
      state: 'running',
      detail: '第 2 步：observe',
      updatedAtMillis: 1,
      ownerDeviceName: '客厅手机',
    })

    expect(task.value?.detail).toBe('「客厅手机」第 2 步：observe')
  })

  it('没有发起设备名时保持原文', () => {
    handleServerMessage({
      type: 'task_status',
      state: 'running',
      detail: '第 2 步：observe',
      updatedAtMillis: 1,
    })

    expect(task.value?.detail).toBe('第 2 步：observe')
  })
})
