package com.ohmytv.server

import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.pairing.MAX_PAIRED_DEVICES
import com.ohmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvAgentControllerTest {
    private val clock = FakeClock()
    private val controller = TvAgentController(clock)

    private fun pair(ip: String, name: String): PairingOutcome.Success {
        val outcome = controller.redeemPairing(controller.issuePairingToken().token, ip, name)
        return assertIs<PairingOutcome.Success>(outcome)
    }

    /** 登记一条测试连接；这里只关心断开回调，任务投递通道留空。 */
    private fun connect(
        deviceId: String,
        connectionId: String,
        closeConnection: (DeviceCloseReason) -> Unit = {},
    ): String? = controller.beginDeviceConnection(deviceId, connectionId, closeConnection, {})

    @Test
    fun `已连接时新设备配对不会把状态改回等待连接`() {
        pair("10.0.0.2", "客厅手机")
        controller.onConnectionOpened()
        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)

        val second = controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.3", "卧室手机")

        assertIs<PairingOutcome.Success>(second)
        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)
        assertEquals(listOf("客厅手机", "卧室手机"), controller.pairedDevices.value.map { it.name })
    }

    @Test
    fun `配对成功后会立即更换二维码令牌`() {
        val firstToken = controller.issuePairingToken().token

        controller.redeemPairing(firstToken, "10.0.0.2", "客厅手机")

        val refreshedToken = controller.pairingToken.value
        assertTrue(refreshedToken != null && refreshedToken != firstToken)
    }

    @Test
    fun `配对成功后设备凭据可以认证而旧凭据不行`() {
        val success = pair("10.0.0.2", "客厅手机")

        assertEquals(success.deviceId, controller.authenticateDevice(success.credential)?.id)
        assertEquals(null, controller.authenticateDevice("不存在的凭据"))
        assertEquals(success.deviceId, controller.validateDeviceCredential(success.credential)?.id)
    }

    @Test
    fun `连接关闭后状态变为已断开`() {
        pair("10.0.0.2", "客厅手机")
        controller.onConnectionOpened()

        controller.onConnectionClosed("测试断开")

        assertEquals(TvConnectionState.DISCONNECTED, controller.connection.value)
    }

    @Test
    fun `同一设备的新连接接管后旧连接关闭不会改回断开`() {
        val deviceId = pair("10.0.0.2", "客厅手机").deviceId
        val firstClosed = mutableListOf<DeviceCloseReason>()
        connect(deviceId, "conn-1") { firstClosed += it }
        controller.onConnectionOpened()

        assertEquals("conn-1", connect(deviceId, "conn-2"))

        // 被顶替的旧连接由服务端立即关闭，关闭码告诉手机端不需要重连。
        assertEquals(listOf(DeviceCloseReason.SUPERSEDED), firstClosed)

        controller.endDeviceConnection("conn-1")
        controller.onConnectionClosed("旧连接关闭")

        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)
        assertFalse(controller.isControlOwner("conn-1"))
        assertTrue(controller.isControlOwner("conn-2"))
    }

    @Test
    fun `最后一台设备断开才回到未连接`() {
        val living = pair("10.0.0.2", "客厅手机").deviceId
        val bedroom = pair("10.0.0.3", "卧室手机").deviceId
        connect(living, "conn-1")
        connect(bedroom, "conn-2")
        controller.onConnectionOpened()

        controller.endDeviceConnection("conn-1")
        controller.onConnectionClosed("客厅手机断开")
        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)

        controller.endDeviceConnection("conn-2")
        controller.onConnectionClosed("卧室手机断开")
        assertEquals(TvConnectionState.DISCONNECTED, controller.connection.value)
    }

    @Test
    fun `移除设备会断开它的连接并让凭据立即失效`() {
        val success = pair("10.0.0.2", "客厅手机")
        val closedReasons = mutableListOf<DeviceCloseReason>()
        connect(success.deviceId, "conn-1") { reason ->
            closedReasons += reason
        }

        assertTrue(controller.revokeDevice(success.deviceId))

        assertEquals(listOf(DeviceCloseReason.DEVICE_REMOVED), closedReasons)
        assertTrue(controller.pairedDevices.value.isEmpty())
        assertEquals(null, controller.validateDeviceCredential(success.credential))
        assertFalse(controller.isControlOwner("conn-1"))
        assertFalse(controller.revokeDevice(success.deviceId), "重复移除同一设备应返回 false")
    }

    @Test
    fun `自动淘汰会留下一条可展示的移除记录`() {
        val clock = FakeClock(currentMillis = 1_000L)
        val controller = TvAgentController(clock)
        repeat(MAX_PAIRED_DEVICES) { index ->
            controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.$index", "手机$index")
        }
        assertEquals(null, controller.autoEvictionNotice.value, "未满额时不应有淘汰记录")

        controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.99", "新手机")

        val notice = assertNotNull(controller.autoEvictionNotice.value)
        assertEquals("手机0", notice.deviceName)
        assertEquals(1_000L, notice.evictedAtMillis)
    }

    @Test
    fun `手动移除设备不会产生自动淘汰记录`() {
        val success = pair("10.0.0.2", "客厅手机")

        controller.revokeDevice(success.deviceId)

        assertEquals(null, controller.autoEvictionNotice.value)
    }

    @Test
    fun `新的自动淘汰记录覆盖上一条`() {
        repeat(MAX_PAIRED_DEVICES) { index ->
            pair("10.0.0.$index", "手机$index")
        }

        pair("10.0.0.99", "新手机一")
        assertEquals("手机0", controller.autoEvictionNotice.value?.deviceName)

        pair("10.0.1.99", "新手机二")

        assertEquals("手机1", controller.autoEvictionNotice.value?.deviceName)
    }

    @Test
    fun `未认证连接配额等于已配对设备数加二`() {
        assertEquals(2, controller.unauthenticatedConnectionCapacity())

        pair("10.0.0.2", "客厅手机")
        pair("10.0.0.3", "卧室手机")

        assertEquals(4, controller.unauthenticatedConnectionCapacity())
    }

    @Test
    fun `配对与自动淘汰都会写入带设备名的审计`() {
        val audit = InMemoryAuditLogger()
        val audited = TvAgentController(clock = clock, auditLogger = audit)
        repeat(MAX_PAIRED_DEVICES) { index ->
            audited.redeemPairing(audited.issuePairingToken().token, "10.0.0.$index", "手机$index")
        }
        val evicted = audited.pairedDevices.value.minByOrNull { it.lastConnectedSeq }

        audited.redeemPairing(audited.issuePairingToken().token, "10.0.0.99", "新手机")

        val events = audit.events()
        val paired = events.filter { it.type == AuditEventType.DEVICE_PAIRED }
        val removed = events.filter { it.type == AuditEventType.DEVICE_REMOVED }
        assertEquals(MAX_PAIRED_DEVICES + 1, paired.size)
        assertEquals(1, removed.size)
        assertTrue(paired.any { it.detail!!.contains("新手机") })
        assertNotNull(evicted)
        assertTrue(removed.single().detail!!.contains(evicted.name))
    }

    @Test
    fun `设备任务占用的设备名可用于忙碌提示`() {
        val success = pair("10.0.0.2", "客厅手机")
        connect(success.deviceId, "conn-1")

        assertNotNull(controller.acquireDeviceTask(success.deviceId, DeviceTaskKind.PLAY))

        val owner = controller.activeDeviceTaskOwner()
        assertEquals(DeviceTaskKind.PLAY, owner?.kind)
        assertEquals("客厅手机", owner?.deviceName)
    }

    @Test
    fun `移除设备时审计里的设备名先脱敏`() {
        val audit = InMemoryAuditLogger()
        val audited = TvAgentController(clock = clock, auditLogger = audit)
        val success = assertIs<PairingOutcome.Success>(
            audited.redeemPairing(
                audited.issuePairingToken().token,
                "10.0.0.2",
                "客厅手机 https://example.com/a.m3u8",
            ),
        )

        assertTrue(audited.revokeDevice(success.deviceId))

        val detail = audit.events().single { it.type == AuditEventType.DEVICE_REMOVED }.detail!!
        assertTrue(detail.contains("客厅手机"), detail)
        assertTrue(detail.contains("已隐藏"), "设备名里的播放地址要脱敏：$detail")
        assertFalse(detail.contains("m3u8"), detail)
    }

    @Test
    fun `电视本地取消会写取消审计并清空取消入口`() {
        val audit = InMemoryAuditLogger()
        val audited = TvAgentController(clock = clock, auditLogger = audit)
        val success = assertIs<PairingOutcome.Success>(
            audited.redeemPairing(audited.issuePairingToken().token, "10.0.0.2", "客厅手机"),
        )
        val slot = assertNotNull(audited.acquireDeviceTask(success.deviceId, DeviceTaskKind.AGENT))
        assertEquals(DeviceTaskKind.AGENT, audited.activeDeviceTask.value?.kind)

        assertEquals(DeviceTaskKind.AGENT, audited.cancelActiveDeviceTask(canceller = null))

        val cancelled = audit.events().single { it.type == AuditEventType.TASK_CANCELLED }
        assertEquals("电视本地取消", cancelled.detail)
        audited.releaseDeviceTask(slot)
        assertNull(audited.activeDeviceTask.value)
    }
}
