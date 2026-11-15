package com.ohmytv.testkit

import com.ohmytv.core.pairing.PairedDeviceSnapshot
import com.ohmytv.core.pairing.PairedDeviceStore

/**
 * 内存版已配对设备存储。
 *
 * 不做加密，直接保存调用方给出的快照，便于 JVM 测试断言淘汰结果与序号；
 * 跨进程持久化与 Keystore 加密由 app 的实现负责。
 */
class InMemoryPairedDeviceStore(
    var snapshot: PairedDeviceSnapshot = PairedDeviceSnapshot(),
) : PairedDeviceStore {

    override fun load(): PairedDeviceSnapshot = snapshot

    override fun save(snapshot: PairedDeviceSnapshot) {
        this.snapshot = snapshot
    }

    override fun clear() {
        snapshot = PairedDeviceSnapshot()
    }
}
