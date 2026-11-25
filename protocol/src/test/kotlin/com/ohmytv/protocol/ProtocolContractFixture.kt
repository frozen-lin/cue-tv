package com.ohmytv.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.reflect.KClass

/**
 * 协议契约的共享数据源：枚举全部 sealed 消息子类的代表实例并编码成 golden fixture。
 *
 * fixture 放在 protocol/fixtures/protocol-contract.json（相对本模块根目录），
 * web 不是 Gradle 模块，其测试通过仓库内相对路径读取同一份文件。
 */
const val PROTOCOL_FIXTURE_PATH: String = "fixtures/protocol-contract.json"

private val prettyJson: Json = Json {
    prettyPrint = true
}

/** 每个 [ClientMessage] sealed 子类的代表实例，字段取值需覆盖全部可编码字段。 */
val clientMessageSamples: Map<KClass<out ClientMessage>, ClientMessage> = mapOf(
    ClientMessage.Auth::class to ClientMessage.Auth(session = "tv-session-0123456789"),
    ClientMessage.Text::class to ClientMessage.Text(text = "播放庆余年"),
    ClientMessage.Confirm::class to ClientMessage.Confirm(id = "confirm-1", approved = true),
    ClientMessage.Answer::class to ClientMessage.Answer(id = "question-1", answer = "第一季"),
    ClientMessage.Cancel::class to ClientMessage.Cancel,
    ClientMessage.Ping::class to ClientMessage.Ping,
    ClientMessage.Search::class to ClientMessage.Search(keyword = "庆余年"),
    ClientMessage.Play::class to ClientMessage.Play(
        keyword = "庆余年",
        cardNodeId = "0.1.2",
        cardTitle = "庆余年",
        cardSource = "天堂影院",
        episode = 3,
        fullscreen = false,
    ),
    ClientMessage.PlaybackAction::class to ClientMessage.PlaybackAction(action = "volume_up"),
    ClientMessage.PluginHistory::class to ClientMessage.PluginHistory(pluginId = "tvbox"),
    ClientMessage.Device::class to ClientMessage.Device(
        action = "set_text",
        nodeId = "0.2.1",
        packageName = "com.fongmi.android.tv",
        key = "title",
        text = "庆余年",
        submit = true,
        expectedText = "搜索",
        expectedResourceId = "search_input",
        expectedBounds = BoundsDto(left = 10, top = 20, right = 300, bottom = 80),
        x = 100,
        y = 200,
        count = 2,
        direction = "up",
        durationMs = 500L,
        reason = "搜索",
    ),
)

/** 每个 [ServerMessage] sealed 子类的代表实例，字段取值需覆盖全部可编码字段。 */
val serverMessageSamples: Map<KClass<out ServerMessage>, ServerMessage> = mapOf(
    ServerMessage.State::class to ServerMessage.State(state = "running", detail = "正在搜索"),
    ServerMessage.ConfirmRequest::class to ServerMessage.ConfirmRequest(
        id = "confirm-1",
        action = "安装应用",
        reason = "危险动作需要用户确认",
    ),
    ServerMessage.QuestionRequest::class to ServerMessage.QuestionRequest(
        id = "question-1",
        question = "看哪一季？",
        defaultValue = "第一季",
    ),
    ServerMessage.ConfirmResult::class to ServerMessage.ConfirmResult(
        id = "confirm-1",
        result = "approved",
        approved = true,
        action = "安装应用",
    ),
    ServerMessage.TaskDone::class to ServerMessage.TaskDone(summary = "已开始播放《庆余年》第 3 集"),
    ServerMessage.TaskStatus::class to ServerMessage.TaskStatus(
        state = "playback",
        detail = "正在起播",
        updatedAtMillis = 1_700_000_000_000L,
        ownerDeviceName = "客厅手机",
    ),
    ServerMessage.Error::class to ServerMessage.Error(
        message = "LLM 未配置",
        code = "LLM_NOT_CONFIGURED",
    ),
    ServerMessage.AgentStep::class to ServerMessage.AgentStep(
        step = 2,
        thought = "需要打开详情页",
        tool = "device_tap",
        summary = "点击详情卡片",
        outcome = "A",
        mediaState = MediaStateDto(playbackState = "playing"),
        path = "slow_path",
        cacheStatus = "slow_path",
    ),
    ServerMessage.DeviceStatus::class to ServerMessage.DeviceStatus(
        status = DeviceStatusDto(
            channel = "accessibility",
            available = true,
            capabilities = DeviceCapabilitiesDto(
                observe = true,
                tap = true,
                setText = true,
                pressKey = true,
                launchApp = true,
                screenshot = true,
                mediaState = true,
                dumpUi = true,
                swipe = true,
            ),
            message = "无障碍已连接",
            activationHint = "无需激活",
            targetPackageName = "com.fongmi.android.tv",
            shizukuState = "ready",
            screenWidth = 1920,
            screenHeight = 1080,
        ),
    ),
    ServerMessage.Observation::class to ServerMessage.Observation(
        observation = ObservationDto(
            packageName = "com.fongmi.android.tv",
            nodes = listOf(
                UiNodeDto(
                    nodeId = "0",
                    depth = 0,
                    bounds = BoundsDto(left = 0, top = 0, right = 1920, bottom = 1080),
                    className = "android.widget.FrameLayout",
                ),
                UiNodeDto(
                    nodeId = "0.1",
                    depth = 1,
                    text = "庆余年",
                    resourceId = "title",
                    className = "android.widget.TextView",
                    bounds = BoundsDto(left = 1, top = 2, right = 3, bottom = 4),
                    clickable = true,
                    focused = true,
                ),
            ),
            timestampMs = 1_700_000_000_000L,
        ),
    ),
    ServerMessage.ActionResult::class to ServerMessage.ActionResult(action = "tap", success = true),
    ServerMessage.Screenshot::class to ServerMessage.Screenshot(
        screenshot = ScreenshotDto(
            mimeType = "image/png",
            dataBase64 = "aGVsbG8=",
            reason = "verify_playback",
        ),
    ),
    ServerMessage.MediaState::class to ServerMessage.MediaState(
        mediaState = MediaStateDto(
            playbackState = "playing",
            positionMs = 12_000L,
            durationMs = 3_600_000L,
            volume = 80,
        ),
    ),
    ServerMessage.SearchResult::class to ServerMessage.SearchResult(
        result = SearchResultDto(
            success = true,
            keyword = "庆余年",
            resultCount = 2,
            totalSources = 3,
            cards = listOf(
                SearchCardDto(
                    title = "庆余年",
                    source = "天堂影院",
                    note = "更新至第 30 集",
                    nodeId = "0.1.2",
                ),
            ),
            source = "remote",
        ),
    ),
    ServerMessage.PlaybackState::class to ServerMessage.PlaybackState(
        state = PlaybackStateDto(
            step = "playing",
            title = "庆余年",
            source = "天堂影院",
            episode = 3,
            fullscreen = true,
            mediaState = MediaStateDto(
                playbackState = "playing",
                positionMs = 12_000L,
                durationMs = 3_600_000L,
                volume = 80,
            ),
            attemptedSources = listOf(
                SourceAttemptDto(
                    source = "天空影院",
                    skipped = true,
                    reason = "BLACK_SCREEN",
                    message = "黑屏",
                ),
            ),
            finalSource = "天堂影院",
        ),
    ),
    ServerMessage.Pong::class to ServerMessage.Pong,
)

/** 读取子类上的协议判别字段名；缺少注解视为协议定义错误。 */
fun KClass<*>.protocolSerialName(): String =
    java.getAnnotation(SerialName::class.java)?.value
        ?: error("$qualifiedName 缺少 @SerialName，无法参与协议契约")

/**
 * 枚举 sealed 直接子类。
 *
 * 不直接用 [KClass.sealedSubclasses]：它依赖 kotlin-reflect，而测试运行时没有该依赖；
 * 模块使用 JVM 17 toolchain，编译产物自带 PermittedSubclasses 属性。
 */
@Suppress("UNCHECKED_CAST")
fun <T : Any> sealedSubclassesOf(type: Class<T>): List<KClass<out T>> =
    type.permittedSubclasses.orEmpty().map { it.kotlin as KClass<out T> }

fun encodeClientSample(sample: ClientMessage): String =
    ProtocolJson.encodeToString(ClientMessage.serializer(), sample)

fun encodeServerSample(sample: ServerMessage): String =
    ProtocolJson.encodeToString(ServerMessage.serializer(), sample)

fun decodeClientSample(raw: String): ClientMessage =
    ProtocolJson.decodeFromString(ClientMessage.serializer(), raw)

fun decodeServerSample(raw: String): ServerMessage =
    ProtocolJson.decodeFromString(ServerMessage.serializer(), raw)

/** 按 serialName 排序构造 fixture，保证重复生成的内容稳定。 */
fun buildProtocolFixture(): JsonObject = buildJsonObject {
    put("client", clientMessageSamples.toJsonObjects(::encodeClientSample))
    put("server", serverMessageSamples.toJsonObjects(::encodeServerSample))
}

fun encodeFixturePretty(fixture: JsonObject): String =
    prettyJson.encodeToString(JsonObject.serializer(), fixture)

private fun <T : Any> Map<KClass<out T>, T>.toJsonObjects(
    encode: (T) -> String,
): JsonObject = buildJsonObject {
    entries
        .sortedBy { (klass, _) -> klass.protocolSerialName() }
        .forEach { (klass, value) ->
            put(klass.protocolSerialName(), prettyJson.parseToJsonElement(encode(value)))
        }
}
