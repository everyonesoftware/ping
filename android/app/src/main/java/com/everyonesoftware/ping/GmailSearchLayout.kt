package com.everyonesoftware.ping

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

private val fieldHeight = 56.dp
private val fieldTopGap = 10.dp
private val fieldInset = 16.dp
private val collapsedSize = 32.dp
private val searchEasing = CubicBezierEasing(0.2f, 0.65f, 0.25f, 1f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GmailSearchLayout(
    showInbox: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onBackToInbox: () -> Unit,
    openSettings: () -> Unit,
    content: @Composable (PaddingValues, Dp) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var focusField by remember { mutableStateOf(false) }
    var focusIcon by remember { mutableStateOf(false) }
    var frameOrigin by remember { mutableStateOf(Offset.Zero) }
    var buttonCenter by remember { mutableStateOf(Offset.Unspecified) }
    var toolbarBottom by remember { mutableFloatStateOf(0f) }
    val fieldFocus = remember { FocusRequester() }
    val iconFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val progress by animateFloatAsState(if (expanded) 1f else 0f, tween(320, easing = searchEasing), label = "Inbox search")

    fun dismissSearch() {
        keyboard?.hide()
        focus.clearFocus()
        focusField = false
        focusIcon = true
        expanded = false
        onQueryChange("")
    }
    BackHandler(showInbox && expanded, onBack = ::dismissSearch)
    LaunchedEffect(showInbox && expanded && progress == 1f && focusField) {
        if (showInbox && expanded && progress == 1f && focusField) {
            if (fieldFocus.requestFocus()) keyboard?.show()
            focusField = false
        }
    }
    LaunchedEffect(showInbox && !expanded && progress == 0f && focusIcon) {
        if (showInbox && !expanded && progress == 0f && focusIcon) {
            iconFocus.requestFocus()
            focusIcon = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .imePadding()
        .onGloballyPositioned { frameOrigin = it.positionInRoot() }
        .onPreviewKeyEvent {
            if (showInbox && expanded && it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                dismissSearch()
                true
            } else false
        }) {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text("Ping", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (!showInbox) IconButton(onClick = onBackToInbox) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to inbox")
                    }
                },
                actions = {
                    if (showInbox) {
                        val showIcon = !expanded && progress == 0f
                        IconButton(onClick = { focusField = true; expanded = true }, enabled = showIcon,
                            modifier = Modifier
                                .onGloballyPositioned { buttonCenter = it.boundsInRoot().center }
                                .focusRequester(iconFocus)
                                .then(if (showIcon) Modifier else Modifier.clearAndSetSemantics {})) {
                            if (showIcon) Icon(Icons.Default.Search, "Search inbox")
                        }
                        IconButton(onClick = openSettings) { Icon(Icons.Default.Settings, "Settings") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.onGloballyPositioned { toolbarBottom = it.boundsInRoot().bottom },
            )
        }) { padding -> content(padding, (fieldTopGap + fieldHeight) * progress) }

        // This layer sits above the toolbar and the list. The same progress reserves list space.
        if (showInbox && (expanded || progress > 0f) && buttonCenter != Offset.Unspecified) {
            val center = buttonCenter - frameOrigin
            val originX = with(density) { center.x.toDp() } - collapsedSize / 2
            val originY = with(density) { center.y.toDp() } - collapsedSize / 2
            val destinationY = with(density) { (toolbarBottom - frameOrigin.y).toDp() } + fieldTopGap
            GmailSearchField(
                query = query,
                onQueryChange = onQueryChange,
                onDismiss = ::dismissSearch,
                focusRequester = fieldFocus,
                progress = progress,
                expanded = expanded,
                modifier = Modifier.align(AbsoluteAlignment.TopLeft)
                    .absoluteOffset(lerp(originX, fieldInset, progress), lerp(originY, destinationY, progress))
                    .width(lerp(collapsedSize, (maxWidth - fieldInset * 2).coerceAtLeast(collapsedSize), progress))
                    .height(lerp(collapsedSize, fieldHeight, progress)),
            )
        }
    }
}

@Composable
private fun GmailSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    focusRequester: FocusRequester,
    progress: Float,
    expanded: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(lerp(16.dp, 14.dp, progress))
    Box(modifier.testTag("gmail-search-motion").clip(shape)
        .background(colors.background.copy(alpha = progress))
        .border(if (focused) 2.dp else 1.dp, (if (focused) colors.primary else colors.outline).copy(alpha = progress), shape)) {
        Icon(Icons.Default.Search, contentDescription = null,
            Modifier.align(Alignment.CenterStart).padding(start = lerp(4.dp, 14.dp, progress)).size(24.dp),
            tint = if (focused) colors.primary else colors.onSurfaceVariant)
        if (expanded && progress > 0.45f) {
            Row(Modifier.fillMaxSize().padding(start = 49.dp, end = 4.dp)
                .graphicsLayer { alpha = ((progress - 0.45f) / 0.45f).coerceIn(0f, 1f) },
                verticalAlignment = Alignment.CenterVertically) {
                val textStyle = MaterialTheme.typography.bodyLarge
                BasicTextField(query, onQueryChange, Modifier.weight(1f).testTag("gmail-search")
                    .focusRequester(focusRequester).onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = "Search emails" },
                    singleLine = true, textStyle = textStyle.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    decorationBox = { innerField ->
                        Box {
                            if (query.isEmpty()) Text("Search inbox", Modifier.clearAndSetSemantics {},
                                color = colors.onSurfaceVariant, style = textStyle, maxLines = 1)
                            innerField()
                        }
                    })
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Dismiss search") }
            }
        }
    }
}
