package app.shard.ui.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.data.ProjectPreview
import app.shard.data.ai.AiConfig
import app.shard.data.ai.AiModel
import app.shard.data.ai.AiProvider
import app.shard.ui.accounts.ErrorText
import app.shard.ui.accounts.LinkChip
import app.shard.ui.accounts.SecretField
import app.shard.ui.components.LiteChip
import app.shard.ui.components.ProjectIcon
import app.shard.ui.components.SectionLabel
import app.shard.ui.components.ShardMarkdown
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassLevel
import app.shard.ui.glass.GlassScaffold
import app.shard.ui.glass.glassCard
import app.shard.ui.glass.liquidGlass
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import app.shard.util.Format
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AiScreen(
    viewModel: AiViewModel,
    onBack: () -> Unit,
    onOpenProject: (ProjectPreview) -> Unit,
) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val context by viewModel.context.collectAsStateWithLifecycle()
    var editingSetup by rememberSaveable { mutableStateOf(false) }
    val showSetup = config == null || editingSetup

    GlassScaffold(
        overlay = {
            AiTopBar(
                subtitle = config?.let { "${it.provider.label} · ${it.model}" },
                showChatActions = !showSetup,
                onBack = if (editingSetup && config != null) ({ editingSetup = false }) else onBack,
                onNewChat = viewModel::newChat,
                onSettings = { editingSetup = true },
            )
            if (!showSetup) {
                InputBar(
                    running = running,
                    context = context,
                    onClearContext = { viewModel.setContext(null) },
                    onSend = viewModel::send,
                    onStop = viewModel::stop,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        },
    ) {
        AnimatedContent(
            targetState = showSetup,
            transitionSpec = { fadeIn(Motion.enter(delay = 60)) togetherWith fadeOut(Motion.exit()) },
            label = "aiMode",
        ) { setup ->
            if (setup) {
                AiSetup(
                    current = config,
                    viewModel = viewModel,
                    onSaved = { editingSetup = false },
                    onDisconnect = {
                        viewModel.disconnect()
                        editingSetup = false
                    },
                )
            } else {
                Conversation(
                    messages = messages,
                    context = context,
                    onSuggestion = viewModel::send,
                    onOpenProject = onOpenProject,
                )
            }
        }
    }
}

@Composable
private fun AiTopBar(
    subtitle: String?,
    showChatActions: Boolean,
    onBack: () -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = Shard.colors
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .widthIn(max = 240.dp)
                    .liquidGlass(Capsule(), GlassLevel.Control)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = colors.accentContent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shard AI", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                }
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (showChatActions) {
            GlassIconButton(Icons.Rounded.EditNote, "New chat", onClick = onNewChat)
            Spacer(Modifier.width(10.dp))
            GlassIconButton(Icons.Rounded.Tune, "AI settings", onClick = onSettings)
        } else {
            Spacer(Modifier.width(46.dp))
        }
    }
}

private val TopBarHeight = 72.dp
private val InputBarHeight = 84.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Conversation(
    messages: List<ChatMessage>,
    context: ProjectPreview?,
    onSuggestion: (String) -> Unit,
    onOpenProject: (ProjectPreview) -> Unit,
) {
    val colors = Shard.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TopBarHeight
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + InputBarHeight + if (context != null) 44.dp else 0.dp
    if (messages.isEmpty()) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(top = top, bottom = bottom)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(64.dp).clip(RoundedRectangle(20.dp)).background(colors.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = colors.accentContent, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("What are you building?", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Ask for mods, check compatibility, or plan a modpack. Shard AI looks things up on Modrinth and CurseForge.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            val suggestions = remember(context) {
                if (context != null) {
                    listOf(
                        "What does ${context.title} do?",
                        "Which loaders and versions does ${context.title} support?",
                        "Suggest mods that pair well with ${context.title}",
                    )
                } else {
                    listOf(
                        "Best performance mods for Fabric 1.21.1",
                        "A cozy farming modpack for NeoForge",
                        "Shaders that run well on a laptop",
                        "Does Sodium work with Iris on 1.21?",
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { s -> LiteChip(s, selected = false, onClick = { onSuggestion(s) }) }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    val reversed = remember(messages) { messages.asReversed() }
    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = bottom + 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
    ) {
        items(reversed, key = { it.id }, contentType = { if (it.fromUser) "user" else "assistant" }) { message ->
            Box(Modifier.animateItem(fadeInSpec = Motion.enter(), placementSpec = Motion.offset, fadeOutSpec = null)) {
                if (message.fromUser) UserBubble(message.text) else AssistantMessage(message, onOpenProject)
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    val colors = Shard.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onAccent,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedRectangle(22.dp))
                .background(colors.accent.copy(alpha = 0.9f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantMessage(message: ChatMessage, onOpenProject: (ProjectPreview) -> Unit) {
    val colors = Shard.colors
    Column(Modifier.fillMaxWidth()) {
        if (message.activities.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.activities.forEach { ActivityChip(it) }
            }
            Spacer(Modifier.height(8.dp))
        }
        when {
            message.text.isNotEmpty() -> ShardMarkdown(message.text, retainState = true)
            message.state == MessageState.Streaming && message.activities.none { it.running } -> TypingDots()
        }
        if (message.projects.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(message.projects, key = { it.key }) { p -> MiniProjectCard(p) { onOpenProject(p) } }
            }
        }
        val note = message.note ?: if (message.state == MessageState.Stopped) "Stopped." else null
        if (note != null) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = if (message.state == MessageState.Failed) colors.danger else colors.textTertiary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall, color = if (message.state == MessageState.Failed) colors.danger else colors.textTertiary)
            }
        }
    }
}

@Composable
private fun ActivityChip(activity: ToolActivity) {
    val colors = Shard.colors
    Row(
        Modifier
            .clip(Capsule())
            .background(colors.textPrimary.copy(alpha = if (colors.isDark) 0.08f else 0.06f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(activity.running, label = "activity") { running ->
            when {
                running -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = colors.accentContent)
                activity.failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = colors.warning, modifier = Modifier.size(13.dp))
                else -> Icon(Icons.Rounded.Check, null, tint = colors.success, modifier = Modifier.size(13.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(activity.label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TypingDots() {
    val colors = Shard.colors
    val transition = rememberInfiniteTransition(label = "typing")
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(600, delayMillis = i * 160, easing = LinearEasing), RepeatMode.Reverse),
                label = "dot$i",
            )
            Box(Modifier.size(7.dp).graphicsLayer { this.alpha = alpha }.background(colors.textSecondary, CircleShape))
        }
    }
}

@Composable
private fun MiniProjectCard(project: ProjectPreview, onClick: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .width(230.dp)
            .glassCard(colors, RoundedRectangle(18.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(project.iconUrl, size = 44.dp, color = project.color)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(project.title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Download, null, tint = colors.textTertiary, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    Format.compact(project.downloads) + " · " + project.source.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun InputBar(
    running: Boolean,
    context: ProjectPreview?,
    onClearContext: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Shard.colors
    val focus = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    fun submit() {
        if (text.isBlank() || running) return
        onSend(text)
        text = ""
    }
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
    ) {
        AnimatedVisibility(visible = context != null, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
            val project = context ?: return@AnimatedVisibility
            Row(
                Modifier
                    .padding(start = 8.dp, bottom = 8.dp)
                    .liquidGlass(Capsule(), GlassLevel.Control, shadow = false)
                    .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProjectIcon(project.iconUrl, size = 24.dp, color = project.color)
                Spacer(Modifier.width(6.dp))
                Text("About ${project.title}", style = MaterialTheme.typography.labelMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                Box(Modifier.size(28.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClearContext), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Remove project context", tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .liquidGlass(RoundedRectangle(28.dp), GlassLevel.Bar)
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (text.isEmpty()) {
                    Text("Ask Shard AI…", style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary)
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accentContent),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            AnimatedContent(
                targetState = running,
                transitionSpec = { (fadeIn(Motion.enter(Motion.SHORT)) + scaleIn(Motion.pop(), initialScale = 0.6f)) togetherWith (fadeOut(Motion.exit()) + scaleOut(Motion.exit(), targetScale = 0.8f)) },
                label = "send",
            ) { isRunning ->
                val enabled = isRunning || text.isNotBlank()
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (enabled) colors.accent else colors.textTertiary.copy(alpha = 0.3f))
                        .clickable(enabled = enabled, role = Role.Button) {
                            if (isRunning) onStop() else {
                                focus.clearFocus()
                                submit()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isRunning) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                        if (isRunning) "Stop" else "Send",
                        tint = colors.onAccent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** Connect a provider: paste a key, Shard guesses the provider, loads its models, then saves. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSetup(
    current: AiConfig?,
    viewModel: AiViewModel,
    onSaved: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var key by rememberSaveable { mutableStateOf(current?.apiKey.orEmpty()) }
    var provider by rememberSaveable { mutableStateOf(current?.provider ?: AiProvider.Anthropic) }
    var providerChosen by rememberSaveable { mutableStateOf(current != null) }
    var baseUrl by rememberSaveable { mutableStateOf(current?.baseUrl.orEmpty()) }
    var model by rememberSaveable { mutableStateOf(current?.model ?: AiProvider.Anthropic.defaultModel.orEmpty()) }
    var models by remember { mutableStateOf<List<AiModel>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var modelFilter by remember { mutableStateOf("") }

    fun draft() = AiConfig(provider = provider, apiKey = key.trim(), model = model.trim(), baseUrl = baseUrl.trim())

    var loadJob by remember { mutableStateOf<Job?>(null) }
    fun loadModels(quiet: Boolean = false) {
        loadJob?.cancel()
        loading = true
        if (!quiet) error = null
        val request = draft().copy(model = model.ifBlank { "unused" })
        loadJob = scope.launch {
            try {
                val result = viewModel.fetchModels(request)
                // The key, provider or endpoint changed meanwhile: this answer is for an old draft.
                if (draft().copy(model = request.model) != request) return@launch
                result
                    .onSuccess { list ->
                        models = list
                        error = null
                        if (model.isBlank() || list.none { it.id == model }) {
                            model = request.provider.suggestModel(list) ?: model
                        }
                    }
                    .onFailure { error = it.message ?: "Couldn't load models." }
            } finally {
                loading = false
            }
        }
    }

    // Guess the provider from the key until the user picks one, then fetch its models once the
    // key looks complete, so most people never have to type a model name.
    LaunchedEffect(key, provider, baseUrl) {
        loadJob?.cancel()
        if (!providerChosen) {
            AiProvider.detect(key)?.let { detected ->
                if (detected != provider) {
                    provider = detected
                    model = detected.defaultModel.orEmpty()
                    models = null
                    return@LaunchedEffect
                }
            }
        }
        val trimmed = key.trim()
        val endpointReady = provider != AiProvider.Custom || baseUrl.trim().startsWith("http")
        if (models == null && trimmed.length >= 20 && endpointReady && !trimmed.contains(' ')) {
            delay(600)
            loadModels(quiet = true)
        }
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TopBarHeight
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(top = top + 8.dp, start = 16.dp, end = 16.dp, bottom = 32.dp)
            .navigationBarsPadding(),
    ) {
        Text("Connect an AI", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            "Paste an API key from Claude (Anthropic), Google Gemini, OpenAI, OpenRouter, Groq, xAI, Mistral, DeepSeek, or any OpenAI-compatible server. Shard recognizes the provider and loads its models. The key is encrypted on this device and only sent to that provider.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth().glassCard(colors, RoundedRectangle(26.dp)).padding(14.dp)) {
            SectionLabel("API key", Modifier.padding(start = 4.dp, bottom = 8.dp))
            SecretField(
                value = key,
                onValueChange = {
                    if (it.trim() != key.trim()) models = null
                    key = it
                    error = null
                },
                placeholder = provider.keyHint,
            )
            Spacer(Modifier.height(16.dp))
            SectionLabel("Provider", Modifier.padding(start = 4.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProvider.entries.forEach { p ->
                    LiteChip(p.label, provider == p, onClick = {
                        providerChosen = true
                        if (p != provider) {
                            provider = p
                            model = p.defaultModel.orEmpty()
                            models = null
                            error = null
                        }
                    })
                }
            }
            if (provider.keysUrl.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val keySource = if (provider == AiProvider.Gemini) "Google AI Studio" else provider.label
                LinkChip("Get a key from $keySource", indent = 0.dp) { runCatching { uri.openUri(provider.keysUrl) } }
            }
            if (provider == AiProvider.Custom) {
                Spacer(Modifier.height(16.dp))
                SectionLabel("Endpoint", Modifier.padding(start = 4.dp, bottom = 8.dp))
                PlainField(value = baseUrl, onValueChange = { baseUrl = it; models = null }, placeholder = "https://host/v1")
            }
            Spacer(Modifier.height(16.dp))
            SectionLabel("Model", Modifier.padding(start = 4.dp, bottom = 8.dp))
            PlainField(value = model, onValueChange = { model = it.trim() }, placeholder = "Model name, or load the list")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiteChip(if (loading) "Loading…" else if (models == null) "Load models" else "Reload models", selected = false, onClick = { if (!loading && key.isNotBlank()) loadModels() })
                if (loading) {
                    Spacer(Modifier.width(10.dp))
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accentContent)
                }
            }
            val list = models
            if (list != null) {
                Spacer(Modifier.height(12.dp))
                if (list.size > 12) {
                    PlainField(value = modelFilter, onValueChange = { modelFilter = it }, placeholder = "Filter ${list.size} models")
                    Spacer(Modifier.height(10.dp))
                }
                val shown = list.filter { modelFilter.isBlank() || modelFilter.lowercase() in it.id.lowercase() || modelFilter.lowercase() in it.displayName.lowercase() }.take(60)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { m ->
                        LiteChip(if (m.displayName != m.id) m.displayName else m.id, model == m.id, onClick = { model = m.id })
                    }
                }
            }
            ErrorText(error)
        }
        Spacer(Modifier.height(18.dp))
        val ready = key.isNotBlank() && model.isNotBlank() && (provider != AiProvider.Custom || baseUrl.startsWith("http"))
        GlassButton(
            text = if (current == null) "Start chatting" else "Save",
            accent = true,
            enabled = ready,
            onClick = {
                viewModel.save(draft())
                onSaved()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (current != null) {
            Spacer(Modifier.height(10.dp))
            GlassButton(text = "Remove AI key", onClick = onDisconnect, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Requests go straight from your phone to the provider and are billed to your key. Shard AI uses lookups on Modrinth and CurseForge to answer.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textTertiary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun PlainField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val colors = Shard.colors
    Box(
        Modifier
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(18.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary, fontWeight = FontWeight.Normal),
            cursorBrush = SolidColor(colors.accentContent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
