    (function () {
        var statusEl = document.getElementById('status');
        var statusTextEl = document.getElementById('status-text');
        var logEl = document.getElementById('log');
        var form = document.getElementById('send-form');
        var input = document.getElementById('text');
        var searchForm = document.getElementById('search-form');
        var searchInput = document.getElementById('search-keyword');
        var searchSummaryEl = document.getElementById('search-summary');
        var searchResultEl = document.getElementById('search-result');
        var searchHintEl = document.getElementById('search-hint');
        var deviceStatusEl = document.getElementById('device-status');
        var deviceStatusTextEl = document.getElementById('device-status-text');
        var deviceHintEl = document.getElementById('device-hint');
        var shizukuStatusEl = document.getElementById('shizuku-status');
        var capabilityStatusEl = document.getElementById('capability-status');
        var activationCommandEl = document.getElementById('activation-command');
        var mediaStatusEl = document.getElementById('media-status');
        var screenshotResultEl = document.getElementById('screenshot-result');
        var screenshotNoteEl = document.getElementById('screenshot-note');
        var screenshotImageEl = document.getElementById('screenshot-image');
        var uiTreeEl = document.getElementById('ui-tree');
        var launchBtn = document.getElementById('btn-launch');
        var observeBtn = document.getElementById('btn-observe');
        var refreshStatusBtn = document.getElementById('btn-refresh-status');
        var upBtn = document.getElementById('btn-up');
        var downBtn = document.getElementById('btn-down');
        var leftBtn = document.getElementById('btn-left');
        var rightBtn = document.getElementById('btn-right');
        var centerBtn = document.getElementById('btn-center');
        var backBtn = document.getElementById('btn-back');
        var homeBtn = document.getElementById('btn-home');
        var playPauseBtn = document.getElementById('btn-playpause');
        var fastForwardBtn = document.getElementById('btn-ff');
        var volumeUpBtn = document.getElementById('btn-volup');
        var volumeDownBtn = document.getElementById('btn-voldown');
        var screenshotBtn = document.getElementById('btn-screenshot');
        var dumpBtn = document.getElementById('btn-dump');
        var mediaBtn = document.getElementById('btn-media');
        var playFirstBtn = document.getElementById('btn-play-first');
        var playEpisodeInput = document.getElementById('play-episode');
        var playbackStatusEl = document.getElementById('playback-status');
        var playbackStatusTextEl = document.getElementById('playback-status-text');
        var playbackDetailEl = document.getElementById('playback-detail');
        var playbackHintEl = document.getElementById('playback-hint');
        var playbackSourcesEl = document.getElementById('playback-sources');
        var playbackBackBtn = document.getElementById('btn-playback-back');
        var agentStatusEl = document.getElementById('agent-status');
        var agentStatusTextEl = document.getElementById('agent-status-text');
        var agentDetailEl = document.getElementById('agent-detail');
        var agentCacheStatusEl = document.getElementById('agent-cache-status');
        var agentStepsEl = document.getElementById('agent-steps');
        var agentCancelBtn = document.getElementById('btn-agent-cancel');
        var confirmLayerEl = document.getElementById('confirm-layer');
        var confirmActionEl = document.getElementById('confirm-action');
        var confirmReasonEl = document.getElementById('confirm-reason');
        var confirmDenyBtn = document.getElementById('btn-confirm-deny');
        var confirmApproveBtn = document.getElementById('btn-confirm-approve');
        var pendingConfirmId = '';
        var questionLayerEl = document.getElementById('question-layer');
        var questionTextEl = document.getElementById('question-text');
        var questionInputEl = document.getElementById('question-input');
        var questionSendBtn = document.getElementById('btn-question-send');
        var questionCancelBtn = document.getElementById('btn-question-cancel');
        var pendingQuestionId = '';
        var agentRunning = false;
        var configForm = document.getElementById('config-form');
        var configBaseUrlInput = document.getElementById('config-base-url');
        var configApiKeyInput = document.getElementById('config-api-key');
        var configModelInput = document.getElementById('config-model');
        var configStatusEl = document.getElementById('config-status');
        var configSaveBtn = document.getElementById('btn-config-save');
        var configTestBtn = document.getElementById('btn-config-test');
        var runtimeStatusEl = document.getElementById('runtime-status');
        var runtimeStatusTimer = null;
        var TASK_STATE_LABELS = {
            idle: '空闲',
            running: '执行中',
            playback: '播放中',
            cancelled: '已取消',
            done: '已完成',
            error: '失败'
        };

        var MAX_TEXT_LENGTH = 1000;
        var MAX_SEARCH_LENGTH = 100;
        var MAX_LOG_ENTRIES = 200;
        var SHIZUKU_LABELS = {
            detecting: '检测中',
            not_installed: '未安装',
            not_running: '未运行',
            unauthorized: '未授权',
            ready: '可用',
            binder_dead: '连接已断开',
            unsupported: '系统不支持'
        };
        var ACTIVATION_COMMAND =
            'adb connect <电视IP>:5555\n' +
            'adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh';

        var socket = null;
        var retryCount = 0;
        var stopped = false;
        var deviceAvailable = false;
        var targetPackageName = '';
        var capabilities = {};
        var observeTimer = null;
        var lastSearchKeyword = '';
        var currentMediaState = null;
        var fastForwardSupported = null;

        var PLAYBACK_STEP_LABELS = {
            searching: '正在搜索',
            selecting_card: '正在选择结果',
            opening_detail: '正在进入详情页',
            selecting_episode: '正在选择剧集',
            starting: '正在起播',
            verifying: '正在确认播放',
            playing: '播放中',
            fullscreen: '正在进入全屏',
            switching_source: '正在换源',
            control: '播放控制',
            done: '完成'
        };
        var PLAYBACK_MEDIA_LABELS = {
            idle: '空闲',
            playing: '播放中',
            paused: '已暂停',
            buffering: '缓冲中',
            unknown: '未知'
        };
        var SOURCE_SKIP_LABELS = {
            BLACK_SCREEN: '黑屏',
            NO_PLAYBACK: '没有播放',
            VIP_REQUIRED: '需要 VIP 会员',
            LOGIN_REQUIRED: '需要登录',
            PURCHASE_REQUIRED: '需要购买或付费',
            TAP_FAILED: '点击失败',
            SOURCE_UNCHANGED: '来源未变化',
            TIMEOUT: '超时',
            DETAIL_NOT_REACHED: '未进入详情页',
            OTHER: '其他原因'
        };
        var AGENT_PATH_LABELS = {
            fast_path_hit: '本次执行：快路径命中，已复用成功路径',
            fast_path_fallback: '本次执行：快路径回退，已改用慢路径',
            slow_path: '本次执行：慢路径，由 LLM 规划'
        };

        function setStatus(text, kind) {
            statusEl.setAttribute('data-kind', kind || 'info');
            statusTextEl.textContent = text;
        }

        function appendLog(role, text) {
            var empty = logEl.querySelector('.log-empty');
            if (empty) {
                empty.remove();
            }
            var entry = document.createElement('div');
            entry.className = 'log-entry';
            entry.setAttribute('data-role', role);
            var roleEl = document.createElement('span');
            roleEl.className = 'role';
            roleEl.textContent = role === 'me' ? '手机发送' : '电视回执';
            var textEl = document.createElement('span');
            textEl.textContent = text;
            entry.appendChild(roleEl);
            entry.appendChild(textEl);
            logEl.appendChild(entry);
            while (logEl.children.length > MAX_LOG_ENTRIES) {
                logEl.removeChild(logEl.firstElementChild);
            }
            logEl.scrollTop = logEl.scrollHeight;
        }

        function setDeviceStatus(text, kind) {
            deviceStatusEl.setAttribute('data-kind', kind || 'info');
            deviceStatusTextEl.textContent = text;
        }

        function setConfigStatus(text, kind) {
            configStatusEl.textContent = text || '';
            configStatusEl.setAttribute('data-kind', kind || 'info');
        }

        function readJsonResponse(response) {
            return response.json().catch(function () {
                return {};
            }).then(function (body) {
                if (!response.ok) {
                    throw new Error(body.error || ('请求失败（' + response.status + '）'));
                }
                return body;
            });
        }

        function renderConfigSummary(config) {
            if (!config) {
                return;
            }
            configBaseUrlInput.value = config.baseUrl || '';
            configModelInput.value = config.model || '';
            configApiKeyInput.value = '';
            configApiKeyInput.placeholder = config.maskedApiKey
                ? '已保存：' + config.maskedApiKey + '（留空保留）'
                : 'sk-...';
            if (config.configured && config.agentAvailable) {
                setConfigStatus('LLM 已配置，Agent 可用', 'ok');
            } else if (config.configured) {
                setConfigStatus('LLM 已保存，但设备控制通道不可用', 'warn');
            } else {
                setConfigStatus('LLM 未配置，Agent 不可用', 'warn');
            }
        }

        function loadConfig() {
            fetch('/api/config', {
                credentials: 'same-origin',
                headers: { 'Accept': 'application/json' }
            }).then(readJsonResponse)
                .then(renderConfigSummary)
                .catch(function (error) {
                    setConfigStatus(error.message || '读取配置失败', 'error');
                });
        }

        function configPayload() {
            return {
                baseUrl: configBaseUrlInput.value.trim(),
                apiKey: configApiKeyInput.value.trim(),
                model: configModelInput.value.trim()
            };
        }

        function saveConfig(event) {
            event.preventDefault();
            var payload = configPayload();
            if (!payload.baseUrl || !payload.model) {
                setConfigStatus('base_url 和模型不能为空', 'warn');
                return;
            }
            configSaveBtn.disabled = true;
            setConfigStatus('正在保存配置', 'info');
            fetch('/api/config', {
                method: 'PUT',
                credentials: 'same-origin',
                headers: {
                    'Content-Type': 'application/json',
                    'Accept': 'application/json'
                },
                body: JSON.stringify(payload)
            }).then(readJsonResponse)
                .then(function (config) {
                    renderConfigSummary(config);
                    configApiKeyInput.value = '';
                    setConfigStatus('配置已保存，Agent 将使用新配置', 'ok');
                    loadRuntimeStatus();
                })
                .catch(function (error) {
                    setConfigStatus(error.message || '保存配置失败', 'error');
                })
                .finally(function () {
                    configSaveBtn.disabled = false;
                });
        }

        function testConfig() {
            var payload = configPayload();
            if (!payload.baseUrl || !payload.model) {
                setConfigStatus('base_url 和模型不能为空', 'warn');
                return;
            }
            configTestBtn.disabled = true;
            setConfigStatus('正在测试连接', 'info');
            fetch('/api/config/test', {
                method: 'POST',
                credentials: 'same-origin',
                headers: {
                    'Content-Type': 'application/json',
                    'Accept': 'application/json'
                },
                body: JSON.stringify(payload)
            }).then(readJsonResponse)
                .then(function (result) {
                    if (result.success) {
                        setConfigStatus('连接成功，模型可用', 'ok');
                    } else {
                        var code = result.code ? result.code + '：' : '';
                        setConfigStatus(code + (result.message || '测试失败'), 'error');
                    }
                })
                .catch(function (error) {
                    setConfigStatus(error.message || '测试失败', 'error');
                })
                .finally(function () {
                    configTestBtn.disabled = false;
                });
        }

        function renderRuntimeStatus(status) {
            runtimeStatusEl.textContent = '';
            if (!status) {
                return;
            }
            var items = [
                [
                    'Shizuku',
                    SHIZUKU_LABELS[status.shizukuState] || status.shizukuState || '未知',
                    status.shizukuState === 'ready' ? 'ok' : 'warn'
                ],
                [
                    '无障碍',
                    status.accessibilityEnabled ? '已启用' : '未启用',
                    status.accessibilityEnabled ? 'ok' : 'warn'
                ],
                [
                    '影视仓',
                    status.targetAppDetected
                        ? (status.targetAppPackageName || '') + ' · ' +
                            (status.targetAppVersion || '版本未知') +
                            (status.targetAppActivePackageName &&
                            status.targetAppActivePackageName !== status.targetAppPackageName
                                ? '\n当前控制目标：' + status.targetAppActivePackageName +
                                    '（重启电视端应用后生效）'
                                : '')
                        : '未检测到，请确认已安装后重新检测',
                    status.targetAppDetected
                        ? (status.targetAppActivePackageName &&
                            status.targetAppActivePackageName !== status.targetAppPackageName
                                ? 'warn'
                                : 'ok')
                        : 'error'
                ],
                [
                    '电视 IP',
                    status.tvIp || '未获取到局域网 IP',
                    status.tvIp ? 'ok' : 'warn'
                ],
                [
                    'LLM 配置',
                    status.llmConfigured
                        ? '已配置 · ' + (status.llmMaskedApiKey || 'API Key 已保存')
                        : '未配置',
                    status.llmConfigured ? 'ok' : 'error'
                ],
                [
                    'Agent',
                    status.agentAvailable ? '可用' : '不可用',
                    status.agentAvailable ? 'ok' : 'error'
                ],
                [
                    '当前任务',
                    (TASK_STATE_LABELS[status.taskState] || status.taskState || '空闲') +
                        (status.taskDetail ? ' · ' + status.taskDetail : ''),
                    'info'
                ]
            ];
            items.forEach(function (item) {
                var row = document.createElement('div');
                row.className = 'status-item';
                row.setAttribute('data-level', item[2]);
                var label = document.createElement('span');
                label.className = 'status-label';
                label.textContent = item[0];
                var value = document.createElement('span');
                value.textContent = item[1];
                row.appendChild(label);
                row.appendChild(value);
                runtimeStatusEl.appendChild(row);
            });
        }

        function loadRuntimeStatus() {
            fetch('/api/status', {
                credentials: 'same-origin',
                headers: { 'Accept': 'application/json' }
            }).then(readJsonResponse)
                .then(renderRuntimeStatus)
                .catch(function () {
                    // 状态轮询失败不覆盖主连接状态，避免刷屏。
                });
        }

        function startRuntimeStatusPolling() {
            stopRuntimeStatusPolling();
            runtimeStatusTimer = window.setInterval(loadRuntimeStatus, 15000);
        }

        function stopRuntimeStatusPolling() {
            if (runtimeStatusTimer) {
                window.clearInterval(runtimeStatusTimer);
                runtimeStatusTimer = null;
            }
        }

        function handleTaskStatus(message) {
            var state = message.state || 'idle';
            var detail = message.detail || '';
            if (state === 'running') {
                setAgentStatus(detail || 'Agent 正在执行', 'info');
                setAgentRunning(true);
            } else if (state === 'playback') {
                setPlaybackStatus(detail || '正在播放', 'info');
            } else if (state === 'cancelled') {
                setAgentStatus(detail || '任务已取消', 'warn');
                setAgentRunning(false);
                hideConfirm();
            } else if (state === 'done') {
                setAgentStatus(detail || '任务完成', 'ok');
                setAgentRunning(false);
            } else if (state === 'error') {
                setAgentStatus(detail || '任务失败', 'error');
                setAgentRunning(false);
            } else {
                setAgentStatus('空闲', 'info');
            }
        }

        function setDeviceButtonsEnabled(enabled) {
            var caps = capabilities || {};
            function set(button, supported) {
                button.disabled = !enabled || !supported;
            }
            set(launchBtn, caps.launchApp);
            set(observeBtn, caps.observe);
            set(upBtn, caps.pressKey);
            set(downBtn, caps.pressKey);
            set(leftBtn, caps.pressKey);
            set(rightBtn, caps.pressKey);
            set(centerBtn, caps.pressKey);
            set(backBtn, caps.pressKey);
            set(homeBtn, caps.pressKey);
            set(playPauseBtn, caps.pressKey);
            set(fastForwardBtn, caps.pressKey);
            set(volumeUpBtn, caps.pressKey);
            set(volumeDownBtn, caps.pressKey);
            set(screenshotBtn, caps.screenshot);
            set(dumpBtn, caps.dumpUi);
            set(mediaBtn, caps.mediaState);
            set(playbackBackBtn, caps.pressKey);
            fastForwardBtn.disabled = !enabled || !caps.pressKey || fastForwardSupported === false;
            updatePlayFirstButton();
            updateCardPlayButtons();
        }

        function updatePlayFirstButton() {
            playFirstBtn.disabled = !deviceAvailable || !lastSearchKeyword || agentRunning;
        }

        function updateCardPlayButtons() {
            var buttons = searchResultEl.querySelectorAll('button[data-play-card]');
            for (var index = 0; index < buttons.length; index += 1) {
                buttons[index].disabled = !deviceAvailable || agentRunning ||
                    !buttons[index].getAttribute('data-play-card');
            }
        }

        function setPlaybackStatus(text, kind) {
            playbackStatusEl.setAttribute('data-kind', kind || 'info');
            playbackStatusTextEl.textContent = text;
        }

        function setPlaybackHint(text) {
            if (!text) {
                playbackHintEl.hidden = true;
                playbackHintEl.textContent = '';
                return;
            }
            playbackHintEl.hidden = false;
            playbackHintEl.textContent = text;
        }

        function setAgentStatus(text, kind) {
            agentStatusEl.setAttribute('data-kind', kind || 'info');
            agentStatusTextEl.textContent = text;
        }

        function setAgentCacheStatus(path) {
            if (!agentCacheStatusEl) {
                return;
            }
            var label = AGENT_PATH_LABELS[path];
            if (!label) {
                agentCacheStatusEl.hidden = true;
                agentCacheStatusEl.textContent = '';
                return;
            }
            agentCacheStatusEl.hidden = false;
            agentCacheStatusEl.textContent = label;
        }

        function setAgentRunning(running) {
            agentRunning = !!running;
            agentCancelBtn.disabled = !agentRunning;
            // Agent 执行期间禁用电视控制，避免与 Agent 动作交错。
            setDeviceButtonsEnabled(!agentRunning && deviceAvailable);
        }

        function appendAgentStep(step) {
            if (!agentStepsEl) {
                return;
            }
            var entry = document.createElement('div');
            entry.className = 'agent-step';
            if (step.outcome) {
                entry.setAttribute('data-outcome', step.outcome);
            }
            var title = document.createElement('span');
            title.className = 'step-title';
            var parts = ['第 ' + (step.step || 0) + ' 步'];
            if (step.tool) {
                parts.push(step.tool);
            }
            if (step.outcome) {
                parts.push(step.outcome);
            }
            title.textContent = parts.join(' · ');
            var body = document.createElement('span');
            body.textContent = step.summary || step.thought || '';
            entry.appendChild(title);
            entry.appendChild(body);
            agentStepsEl.appendChild(entry);
            while (agentStepsEl.children.length > 50) {
                agentStepsEl.removeChild(agentStepsEl.firstElementChild);
            }
            agentStepsEl.scrollTop = agentStepsEl.scrollHeight;
        }

        function showConfirm(request) {
            pendingConfirmId = request.id || '';
            confirmActionEl.textContent = '动作：' + (request.action || '未知');
            confirmReasonEl.textContent = (request.reason || '') +
                '\n电视端也会弹出确认层；15 秒内未操作将自动拒绝。';
            confirmLayerEl.hidden = false;
            confirmDenyBtn.focus();
        }

        function hideConfirm() {
            pendingConfirmId = '';
            confirmLayerEl.hidden = true;
            hideQuestion();
        }

        function sendConfirm(approved) {
            if (!pendingConfirmId) {
                return;
            }
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setAgentStatus('尚未连接电视，无法回传确认结果', 'warn');
                return;
            }
            socket.send(JSON.stringify({
                type: 'confirm',
                id: pendingConfirmId,
                approved: !!approved
            }));
            setAgentStatus(approved ? '已回传：允许' : '已回传：拒绝', 'info');
            hideConfirm();
        }

        function showQuestion(request) {
            pendingQuestionId = request.id || '';
            questionTextEl.textContent = request.question || '请补充信息';
            questionInputEl.value = request.defaultValue || '';
            questionLayerEl.hidden = false;
            questionInputEl.focus();
        }

        function hideQuestion() {
            pendingQuestionId = '';
            questionLayerEl.hidden = true;
        }

        function sendAnswer() {
            if (!pendingQuestionId) {
                return;
            }
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setAgentStatus('尚未连接电视，无法回传回答', 'warn');
                return;
            }
            socket.send(JSON.stringify({
                type: 'answer',
                id: pendingQuestionId,
                answer: questionInputEl.value
            }));
            setAgentStatus('已回传回答', 'info');
            hideQuestion();
        }

        function parseEpisode() {
            var raw = playEpisodeInput ? playEpisodeInput.value : '1';
            var value = parseInt(raw, 10);
            if (!isFinite(value) || value < 1) {
                return 1;
            }
            return Math.min(value, 500);
        }

        function sendPlay(keyword, card) {
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setPlaybackStatus('尚未连接电视，请等待重连', 'warn');
                return;
            }
            if (agentRunning) {
                setPlaybackStatus('Agent 任务进行中，请稍后再试', 'warn');
                return;
            }
            if (!deviceAvailable) {
                setPlaybackStatus('设备控制不可用，请先启用无障碍服务或 Shizuku', 'warn');
                return;
            }
            var message = {
                type: 'play',
                episode: parseEpisode(),
                fullscreen: true
            };
            if (card) {
                if (!card.nodeId) {
                    setPlaybackStatus('这张结果卡片缺少可播放节点，请重新搜索', 'warn');
                    return;
                }
                message.cardNodeId = card.nodeId;
                message.cardTitle = card.title || '';
                message.cardSource = card.source || '';
            } else if (keyword) {
                message.keyword = keyword;
            } else {
                setPlaybackStatus('请先搜索或选择一个结果', 'warn');
                return;
            }
            setPlaybackStatus('正在准备播放', 'info');
            setPlaybackHint('');
            socket.send(JSON.stringify(message));
        }

        function sendPlaybackAction(action) {
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setPlaybackStatus('尚未连接电视，请等待重连', 'warn');
                return;
            }
            if (agentRunning) {
                setPlaybackStatus('Agent 任务进行中，请稍后再试', 'warn');
                return;
            }
            if (!deviceAvailable) {
                setPlaybackStatus('设备控制不可用，请先启用无障碍服务或 Shizuku', 'warn');
                return;
            }
            setPlaybackStatus('正在发送播放控制', 'info');
            socket.send(JSON.stringify({ type: 'playback_action', action: action }));
        }

        function updatePlayPauseLabel() {
            var paused = currentMediaState && currentMediaState.playbackState === 'paused';
            playPauseBtn.textContent = paused ? '继续' : '暂停';
        }

        function applyFastForwardSupport(supported) {
            if (supported === undefined || supported === null) {
                fastForwardSupported = null;
                fastForwardBtn.textContent = '快进（待验证）';
                fastForwardBtn.disabled = !deviceAvailable || !capabilities.pressKey;
                return;
            }
            fastForwardSupported = !!supported;
            fastForwardBtn.textContent = fastForwardSupported ? '快进' : '快进（暂不可用）';
            fastForwardBtn.disabled = !deviceAvailable || !capabilities.pressKey || !fastForwardSupported;
        }

        function renderSourceAttempts(attempts, finalSource) {
            while (playbackSourcesEl.firstChild) {
                playbackSourcesEl.removeChild(playbackSourcesEl.firstChild);
            }
            var list = Array.isArray(attempts) ? attempts : [];
            if (list.length === 0 && !finalSource) {
                playbackSourcesEl.hidden = true;
                return;
            }
            playbackSourcesEl.hidden = false;
            list.forEach(function (attempt) {
                var line = document.createElement('p');
                line.className = 'source-line';
                var text = '来源：' + (attempt.source || '未知');
                if (attempt.success) {
                    text += ' · 可用';
                    line.setAttribute('data-kind', 'success');
                } else if (attempt.skipped) {
                    text += ' · 已跳过';
                    line.setAttribute('data-kind', 'skip');
                }
                if (attempt.reason) {
                    text += '（' + (SOURCE_SKIP_LABELS[attempt.reason] || attempt.reason) + '）';
                }
                if (attempt.message) {
                    text += ' · ' + attempt.message;
                }
                line.textContent = text;
                playbackSourcesEl.appendChild(line);
            });
            if (finalSource) {
                var finalLine = document.createElement('p');
                finalLine.className = 'source-line';
                finalLine.setAttribute('data-kind', 'success');
                finalLine.textContent = '最终来源：' + finalSource;
                playbackSourcesEl.appendChild(finalLine);
            }
        }

        function renderPlaybackState(state) {
            if (!state) {
                return;
            }
            applyFastForwardSupport(state.fastForwardSupported);
            renderSourceAttempts(state.attemptedSources, state.finalSource);
            var stepLabel = PLAYBACK_STEP_LABELS[state.step] || state.step;
            var parts = [stepLabel];
            if (state.title) {
                var titleText = '《' + state.title + '》';
                if (typeof state.episode === 'number') {
                    titleText += ' 第 ' + state.episode + ' 集';
                }
                parts.push(titleText);
            }
            if (state.mediaState) {
                currentMediaState = state.mediaState;
                parts.push('状态：' + (PLAYBACK_MEDIA_LABELS[state.mediaState.playbackState] || state.mediaState.playbackState));
                renderMediaState(state.mediaState);
                updatePlayPauseLabel();
            }
            if (state.fullscreen) {
                parts.push('全屏');
            }
            playbackDetailEl.textContent = parts.join(' · ');
            if (state.success === false) {
                setPlaybackStatus(state.error || '播放失败', 'error');
                var hint = state.error || '播放失败';
                if (state.errorCode) {
                    hint += '（' + state.errorCode + '）';
                }
                if (state.suggestion) {
                    hint += '\n' + state.suggestion;
                }
                setPlaybackHint(hint);
                return;
            }
            setPlaybackHint('');
            setPlaybackStatus(parts.join(' · '), state.step === 'done' || state.step === 'playing' ? 'ok' : 'info');
        }

        function sendDevice(action, payload) {
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setDeviceStatus('尚未连接电视，请等待重连', 'warn');
                return;
            }
            if (agentRunning && action !== 'status') {
                setDeviceStatus('Agent 任务进行中，请稍后再试', 'warn');
                return;
            }
            if (!deviceAvailable && action !== 'status') {
                setDeviceStatus('设备控制不可用，请先启用无障碍服务', 'warn');
                return;
            }
            var message = { type: 'device', action: action };
            if (payload) {
                Object.keys(payload).forEach(function (key) {
                    message[key] = payload[key];
                });
            }
            socket.send(JSON.stringify(message));
        }

        function requestDeviceStatus() {
            sendDevice('status');
        }

        function requestObservation() {
            sendDevice('observe');
        }

        function scheduleObservation(delayMs) {
            if (observeTimer) {
                window.clearTimeout(observeTimer);
            }
            observeTimer = window.setTimeout(function () {
                observeTimer = null;
                requestObservation();
            }, delayMs);
        }

        function renderDeviceStatus(status) {
            deviceAvailable = !!status.available;
            capabilities = status.capabilities || {};
            if (status.targetPackageName) {
                targetPackageName = status.targetPackageName;
            }
            setDeviceButtonsEnabled(deviceAvailable);
            var channelName = status.channel === 'accessibility' ? '无障碍通道'
                : status.channel === 'shizuku' ? 'Shizuku 通道' : '无可用通道';
            if (status.available) {
                var detail = status.message ? '：' + status.message : '';
                setDeviceStatus(channelName + '已就绪' + detail, 'ok');
            } else {
                setDeviceStatus(channelName + '不可用：' + (status.message || '未知原因'), 'error');
            }

            if (status.shizukuState) {
                var shizukuLabel = SHIZUKU_LABELS[status.shizukuState] || status.shizukuState;
                shizukuStatusEl.hidden = false;
                shizukuStatusEl.textContent = 'Shizuku 状态：' + shizukuLabel;
            } else {
                shizukuStatusEl.hidden = true;
                shizukuStatusEl.textContent = '';
            }

            var abilityNames = [];
            if (capabilities.observe) {
                abilityNames.push('读取界面');
            }
            if (capabilities.pressKey) {
                abilityNames.push('按键');
            }
            if (capabilities.setText) {
                abilityNames.push('文本输入');
            }
            if (capabilities.screenshot) {
                abilityNames.push('截图');
            }
            if (capabilities.mediaState) {
                abilityNames.push('媒体状态');
            }
            if (capabilities.swipe) {
                abilityNames.push('滑动');
            }
            capabilityStatusEl.textContent = deviceAvailable
                ? '当前能力：' + (abilityNames.length ? abilityNames.join('、') : '无')
                : '';

            if (status.activationHint) {
                deviceHintEl.hidden = false;
                deviceHintEl.textContent = status.activationHint;
            } else {
                deviceHintEl.hidden = true;
                deviceHintEl.textContent = '';
            }

            var needsActivation = status.shizukuState && status.shizukuState !== 'ready';
            if (needsActivation) {
                activationCommandEl.hidden = false;
                activationCommandEl.textContent = 'Shizuku 激活命令：\n' + ACTIVATION_COMMAND;
            } else {
                activationCommandEl.hidden = true;
                activationCommandEl.textContent = '';
            }
        }

        function renderScreenshot(shot) {
            screenshotResultEl.hidden = false;
            screenshotImageEl.hidden = true;
            screenshotImageEl.removeAttribute('src');
            if (shot.error) {
                screenshotNoteEl.textContent = '截图失败：' + shot.error;
                return;
            }
            if (!shot.dataBase64) {
                screenshotNoteEl.textContent = '没有获取到截图';
                return;
            }
            var mimeType = shot.mimeType || 'image/png';
            screenshotImageEl.src = 'data:' + mimeType + ';base64,' + shot.dataBase64;
            screenshotImageEl.hidden = false;
            screenshotNoteEl.textContent = shot.isBlack
                ? '截图已获取；当前画面可能黑屏，常见于 Surface 渲染的视频源'
                : '截图已获取';
        }

        function renderMediaState(media) {
            var labels = {
                idle: '空闲',
                playing: '播放中',
                paused: '已暂停',
                buffering: '缓冲中',
                unknown: '未知'
            };
            var parts = ['播放状态：' + (labels[media.playbackState] || media.playbackState)];
            if (typeof media.positionMs === 'number' && media.positionMs >= 0) {
                parts.push('位置：' + formatDuration(media.positionMs));
            }
            if (typeof media.durationMs === 'number' && media.durationMs > 0) {
                parts.push('时长：' + formatDuration(media.durationMs));
            }
            if (typeof media.volume === 'number') {
                parts.push('音量：' + media.volume);
            }
            mediaStatusEl.hidden = false;
            mediaStatusEl.textContent = parts.join(' · ');
        }

        function formatDuration(valueMs) {
            var totalSeconds = Math.max(0, Math.floor(valueMs / 1000));
            var minutes = Math.floor(totalSeconds / 60);
            var seconds = totalSeconds % 60;
            return minutes + ':' + (seconds < 10 ? '0' : '') + seconds;
        }

        function renderObservation(observation) {
            uiTreeEl.textContent = '';
            if (observation.error) {
                var errorEl = document.createElement('div');
                errorEl.className = 'tree-error';
                errorEl.textContent = observation.error;
                uiTreeEl.appendChild(errorEl);
            }
            var nodes = observation.nodes || [];
            nodes.forEach(function (node) {
                uiTreeEl.appendChild(buildNodeRow(node));
            });
            if (!nodes.length && !observation.error) {
                var emptyEl = document.createElement('p');
                emptyEl.className = 'log-empty';
                emptyEl.textContent = '当前界面没有可读节点';
                uiTreeEl.appendChild(emptyEl);
            }
            if (observation.truncated) {
                var truncatedEl = document.createElement('p');
                truncatedEl.className = 'log-empty';
                truncatedEl.textContent = '节点过多，已截断显示';
                uiTreeEl.appendChild(truncatedEl);
            }
        }

        function buildNodeRow(node) {
            var row = document.createElement('div');
            row.className = 'tree-row';
            var depth = Math.min(node.depth || 0, 12);
            row.style.paddingLeft = (10 + depth * 14) + 'px';
            if (node.focused) {
                row.setAttribute('data-focused', 'true');
            }
            if (node.clickable) {
                row.setAttribute('data-clickable', 'true');
            }

            var label = document.createElement('div');
            label.className = 'tree-text';
            label.textContent = node.text || node.contentDescription || node.className || '(无文本)';
            row.appendChild(label);

            var meta = document.createElement('div');
            meta.className = 'tree-meta';
            var parts = [];
            if (node.resourceId) {
                parts.push(node.resourceId);
            }
            if (node.className) {
                parts.push(node.className);
            }
            if (node.bounds) {
                parts.push('[' + node.bounds.left + ',' + node.bounds.top + '][' +
                    node.bounds.right + ',' + node.bounds.bottom + ']');
            }
            parts.push('id=' + node.nodeId);
            if (node.focused) {
                parts.push('已聚焦');
            }
            meta.textContent = parts.join(' · ');
            row.appendChild(meta);

            if (node.clickable) {
                var tapButton = document.createElement('button');
                tapButton.type = 'button';
                tapButton.textContent = '点击';
                tapButton.addEventListener('click', function () {
                    setDeviceStatus('正在点击节点 ' + node.nodeId, 'info');
                    sendDevice('tap', {
                        nodeId: node.nodeId,
                        expectedText: node.text || node.contentDescription || null,
                        expectedResourceId: node.resourceId || null,
                        expectedBounds: node.bounds || null,
                    });
                });
                row.appendChild(tapButton);
            }
            return row;
        }

        function handleActionResult(message) {
            if (message.success) {
                setDeviceStatus('操作成功：' + actionLabel(message.action), 'ok');
                var noRefresh = message.action === 'observe' || message.action === 'status' ||
                    message.action === 'dump_ui' || message.action === 'screenshot' ||
                    message.action === 'media_state';
                if (!noRefresh) {
                    scheduleObservation(700);
                }
            } else {
                setDeviceStatus(message.error || '设备操作失败', 'error');
                var errorText = message.error || '';
                if (errorText.indexOf('无障碍服务未启用') >= 0 ||
                    errorText.indexOf('Shizuku') >= 0) {
                    requestDeviceStatus();
                }
            }
        }

        function actionLabel(action) {
            if (action === 'launch_app') {
                return '已启动应用';
            }
            if (action === 'tap') {
                return '已点击节点';
            }
            if (action === 'set_text') {
                return '已输入文本';
            }
            if (action === 'press_key') {
                return '已发送按键';
            }
            if (action === 'swipe') {
                return '已滑动';
            }
            if (action === 'observe') {
                return '已读取界面';
            }
            if (action === 'dump_ui') {
                return '已读取 UI dump';
            }
            if (action === 'screenshot') {
                return '已获取截图';
            }
            if (action === 'media_state') {
                return '已读取媒体状态';
            }
            return action;
        }

        function renderSearchResult(result) {
            searchResultEl.textContent = '';
            searchHintEl.hidden = true;
            searchHintEl.textContent = '';
            lastSearchKeyword = (result && result.keyword) || '';
            updatePlayFirstButton();
            if (!result) {
                return;
            }

            if (result.success) {
                var count = typeof result.resultCount === 'number' ? result.resultCount : 0;
                var total = typeof result.totalSources === 'number' ? result.totalSources : 0;
                var sourceLabel = result.source === 'remote' ? '远程接口'
                    : result.source === 'ui' ? '界面搜索' : '';
                var prefix = result.fallbackUsed ? '已回退界面搜索 · ' : '';
                var suffix = sourceLabel ? ' · ' + sourceLabel : '';
                searchSummaryEl.textContent = prefix + '搜索(' + count + '/' + total + ')' + suffix;
            } else {
                searchSummaryEl.textContent = '搜索失败' +
                    (result.errorCode ? '（' + result.errorCode + '）' : '');
                var hint = result.error || '搜索失败';
                if (result.suggestion) {
                    hint += '\n' + result.suggestion;
                }
                searchHintEl.hidden = false;
                searchHintEl.textContent = hint;
            }

            var cards = result.cards || [];
            cards.forEach(function (card) {
                var cardEl = document.createElement('div');
                cardEl.className = 'search-card';

                var titleEl = document.createElement('div');
                titleEl.className = 'search-card-title';
                titleEl.textContent = card.title || '';
                cardEl.appendChild(titleEl);

                var metaParts = [];
                if (card.source) {
                    metaParts.push('来源：' + card.source);
                }
                if (card.note) {
                    metaParts.push(card.note);
                }
                if (metaParts.length) {
                    var metaEl = document.createElement('div');
                    metaEl.className = 'search-card-meta';
                    metaEl.textContent = metaParts.join(' · ');
                    cardEl.appendChild(metaEl);
                }

                var actionsEl = document.createElement('div');
                actionsEl.className = 'search-card-actions';
                var playButton = document.createElement('button');
                playButton.type = 'button';
                playButton.textContent = '播放';
                playButton.setAttribute('data-play-card', card.nodeId || '');
                playButton.disabled = !card.nodeId || !deviceAvailable;
                playButton.addEventListener('click', function () {
                    sendPlay(null, card);
                });
                actionsEl.appendChild(playButton);
                cardEl.appendChild(actionsEl);
                searchResultEl.appendChild(cardEl);
            });
            updateCardPlayButtons();

            if (result.success && cards.length === 0) {
                var emptyEl = document.createElement('p');
                emptyEl.className = 'log-empty';
                emptyEl.textContent = result.resultCount > 0
                    ? '结果页没有可读卡片，请在电视上查看搜索结果。'
                    : '没有找到相关结果。';
                searchResultEl.appendChild(emptyEl);
            }
        }

        function scheduleReconnect() {
            if (stopped) {
                return;
            }
            var delayMs = Math.min(10000, 500 * Math.pow(2, retryCount));
            retryCount += 1;
            setStatus('连接已断开，' + (delayMs / 1000).toFixed(1) + ' 秒后重连', 'warn');
            window.setTimeout(connect, delayMs);
        }

        function connect() {
            if (stopped) {
                return;
            }
            var scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
            socket = new WebSocket(scheme + '://' + window.location.host + '/ws');

            socket.onopen = function () {
                retryCount = 0;
                setStatus('已连接电视', 'ok');
                setAgentRunning(false);
                requestDeviceStatus();
                loadConfig();
                loadRuntimeStatus();
                startRuntimeStatusPolling();
            };

            socket.onmessage = function (event) {
                var message;
                try {
                    message = JSON.parse(event.data);
                } catch (error) {
                    return;
                }
                if (message.type === 'state') {
                    if (message.state === 'connected') {
                        setStatus('已连接电视', 'ok');
                    } else if (message.state === 'received') {
                        setStatus('电视已收到文字', 'ok');
                        appendLog('tv', message.detail || '');
                    } else if (message.state === 'cancelled') {
                        setStatus('已发送取消请求', 'ok');
                        setAgentStatus(message.detail || '任务已取消', 'warn');
                        setAgentRunning(false);
                        hideConfirm();
                    } else if (message.state === 'running') {
                        setAgentStatus(message.detail || 'Agent 正在执行', 'info');
                        agentDetailEl.textContent = message.detail || '';
                        setAgentRunning(true);
                    } else if (message.state === 'searching') {
                        searchSummaryEl.textContent = '正在搜索：' + (message.detail || '');
                        searchResultEl.textContent = '';
                        searchHintEl.hidden = true;
                        searchHintEl.textContent = '';
                    } else if (message.state === 'playback') {
                        setPlaybackStatus(message.detail || '正在处理播放请求', 'info');
                        setPlaybackHint('');
                    } else {
                        setStatus(message.detail || message.state || '状态已更新', 'info');
                    }
                } else if (message.type === 'error') {
                    setStatus(message.message || '电视端返回错误', 'error');
                    if (agentRunning || message.code) {
                        setAgentStatus(message.message || 'Agent 执行失败', 'error');
                        setAgentRunning(false);
                        hideConfirm();
                    }
                } else if (message.type === 'agent_step') {
                    setAgentCacheStatus(message.path || message.cacheStatus);
                    appendAgentStep(message);
                    agentDetailEl.textContent = message.summary || message.thought || '';
                } else if (message.type === 'confirm_request') {
                    setAgentStatus('等待确认：' + (message.action || '危险操作'), 'warn');
                    showConfirm(message);
                } else if (message.type === 'question_request') {
                    setAgentStatus('等待回答：' + (message.question || '需要补充信息'), 'warn');
                    showQuestion(message);
                } else if (message.type === 'confirm_result') {
                    var confirmLabel = message.result === 'approved' ? '已允许'
                        : message.result === 'timeout' ? '超时拒绝' : '已拒绝';
                    var confirmDetail = message.action ? '：' + message.action : '';
                    setAgentStatus(confirmLabel + confirmDetail,
                        message.result === 'approved' ? 'ok' : 'warn');
                    appendLog('tv', confirmLabel + confirmDetail);
                    hideConfirm();
                } else if (message.type === 'device_status') {
                    renderDeviceStatus(message.status || {});
                } else if (message.type === 'observation') {
                    renderObservation(message.observation || {});
                } else if (message.type === 'screenshot') {
                    renderScreenshot(message.screenshot || {});
                } else if (message.type === 'media_state') {
                    renderMediaState(message.mediaState || {});
                } else if (message.type === 'action_result') {
                    handleActionResult(message);
                } else if (message.type === 'search_result') {
                    renderSearchResult(message.result || {});
                } else if (message.type === 'playback_state') {
                    renderPlaybackState(message.state || {});
                } else if (message.type === 'task_done') {
                    setStatus(message.summary || '任务完成', 'ok');
                    setPlaybackStatus(message.summary || '任务完成', 'ok');
                    setAgentStatus(message.summary || '任务完成', 'ok');
                    setAgentRunning(false);
                    hideConfirm();
                } else if (message.type === 'task_status') {
                    handleTaskStatus(message);
                }
            };

            socket.onclose = function (event) {
                socket = null;
                deviceAvailable = false;
                stopRuntimeStatusPolling();
                if (observeTimer) {
                    window.clearTimeout(observeTimer);
                    observeTimer = null;
                }
                setDeviceButtonsEnabled(false);
                setAgentRunning(false);
                hideConfirm();
                if (stopped) {
                    return;
                }
                if (event.code === 4401) {
                    setStatus('会话已失效，请重新扫描电视上的二维码', 'error');
                    return;
                }
                if (event.code === 1008) {
                    var occupied = event.reason && event.reason.indexOf('已有其他设备') >= 0;
                    setStatus(
                        occupied ? '已有其他设备在控制电视，本页已停止连接'
                            : '未被授权，请重新扫描电视上的二维码',
                        'error'
                    );
                    return;
                }
                scheduleReconnect();
            };

            socket.onerror = function () {
                // 浏览器随后会触发 onclose，由 onclose 统一处理重连。
            };
        }

        launchBtn.addEventListener('click', function () {
            if (!targetPackageName) {
                setDeviceStatus('尚未获取目标应用包名，请重新检测', 'warn');
                return;
            }
            setDeviceStatus('正在启动影视仓', 'info');
            sendDevice('launch_app', { packageName: targetPackageName });
        });

        observeBtn.addEventListener('click', function () {
            setDeviceStatus('正在读取界面', 'info');
            requestObservation();
        });

        function sendKey(label, key) {
            setDeviceStatus('正在发送' + label, 'info');
            sendDevice('press_key', { key: key });
        }

        upBtn.addEventListener('click', function () { sendKey('方向上键', 'DPAD_UP'); });
        downBtn.addEventListener('click', function () { sendKey('方向下键', 'DPAD_DOWN'); });
        leftBtn.addEventListener('click', function () { sendKey('方向左键', 'DPAD_LEFT'); });
        rightBtn.addEventListener('click', function () { sendKey('方向右键', 'DPAD_RIGHT'); });
        centerBtn.addEventListener('click', function () { sendKey('确认键', 'DPAD_CENTER'); });
        backBtn.addEventListener('click', function () { sendKey('返回键', 'BACK'); });
        homeBtn.addEventListener('click', function () { sendKey('主页键', 'HOME'); });
        playPauseBtn.addEventListener('click', function () { sendPlaybackAction('play_pause'); });
        fastForwardBtn.addEventListener('click', function () { sendPlaybackAction('fast_forward'); });
        volumeUpBtn.addEventListener('click', function () { sendPlaybackAction('volume_up'); });
        volumeDownBtn.addEventListener('click', function () { sendPlaybackAction('volume_down'); });
        playbackBackBtn.addEventListener('click', function () { sendPlaybackAction('back'); });
        playFirstBtn.addEventListener('click', function () { sendPlay(lastSearchKeyword, null); });

        screenshotBtn.addEventListener('click', function () {
            setDeviceStatus('正在获取截图', 'info');
            sendDevice('screenshot', { reason: '手机网页手动截图' });
        });

        dumpBtn.addEventListener('click', function () {
            setDeviceStatus('正在读取 UI dump', 'info');
            sendDevice('dump_ui', { reason: '手机网页手动读取' });
        });

        mediaBtn.addEventListener('click', function () {
            setDeviceStatus('正在读取媒体状态', 'info');
            sendDevice('media_state');
        });

        refreshStatusBtn.addEventListener('click', function () {
            setDeviceStatus('正在重新检测设备状态', 'info');
            requestDeviceStatus();
        });

        form.addEventListener('submit', function (event) {
            event.preventDefault();
            var text = input.value.trim();
            if (!text) {
                setStatus('请先输入要发送的文字', 'warn');
                return;
            }
            if (text.length > MAX_TEXT_LENGTH) {
                setStatus('文字不能超过 ' + MAX_TEXT_LENGTH + ' 个字符', 'warn');
                return;
            }
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setStatus('尚未连接电视，请等待重连', 'warn');
                return;
            }
            socket.send(JSON.stringify({ type: 'text', text: text }));
            setAgentCacheStatus('');
            appendLog('me', text);
            setStatus('已发送，等待电视回执', 'info');
            input.value = '';
            input.focus();
        });

        input.addEventListener('keydown', function (event) {
            if (event.key === 'Enter' && !event.shiftKey) {
                event.preventDefault();
                form.requestSubmit();
            }
        });

        searchForm.addEventListener('submit', function (event) {
            event.preventDefault();
            var keyword = searchInput.value.trim();
            if (!keyword) {
                searchSummaryEl.textContent = '请先输入片名';
                return;
            }
            if (keyword.length > MAX_SEARCH_LENGTH) {
                searchSummaryEl.textContent = '片名不能超过 ' + MAX_SEARCH_LENGTH + ' 个字符';
                return;
            }
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                searchSummaryEl.textContent = '尚未连接电视，请等待重连';
                return;
            }
            socket.send(JSON.stringify({ type: 'search', keyword: keyword }));
            searchSummaryEl.textContent = '正在搜索：' + keyword;
            searchResultEl.textContent = '';
            searchHintEl.hidden = true;
            searchHintEl.textContent = '';
            searchInput.focus();
        });

        window.addEventListener('beforeunload', function () {
            stopped = true;
            if (socket) {
                socket.close();
            }
        });

        agentCancelBtn.addEventListener('click', function () {
            if (!socket || socket.readyState !== WebSocket.OPEN) {
                setAgentStatus('尚未连接电视，无法取消任务', 'warn');
                return;
            }
            setAgentStatus('正在取消任务', 'warn');
            socket.send(JSON.stringify({ type: 'cancel' }));
        });

        confirmDenyBtn.addEventListener('click', function () {
            sendConfirm(false);
        });

        confirmApproveBtn.addEventListener('click', function () {
            sendConfirm(true);
        });

        questionSendBtn.addEventListener('click', sendAnswer);
        questionCancelBtn.addEventListener('click', hideQuestion);
        questionInputEl.addEventListener('keydown', function (event) {
            if (event.key === 'Enter') {
                event.preventDefault();
                sendAnswer();
            }
        });

        configForm.addEventListener('submit', saveConfig);
        configTestBtn.addEventListener('click', testConfig);

        connect();
    })();
