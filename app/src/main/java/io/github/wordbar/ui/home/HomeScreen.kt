package io.github.wordbar.ui.home

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wordbar.di.AppContainer
import io.github.wordbar.engine.SessionStartResult
import io.github.wordbar.model.StudySessionMode
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.ui.components.ActivePulseDot
import io.github.wordbar.ui.components.BounceSurface
import kotlinx.coroutines.launch

/**
 * Minimalist Tab 1 study entry screen with user avatar, search bar, and stacked Learn/Review controls.
 */
@Composable
fun HomeScreen(
    container: AppContainer,
    onNavigateToSearch: () -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val snapshot by container.coordinator.snapshot.collectAsState()
    val settings by container.coordinator.settings.collectAsState()
    val bookProgress by remember(container, settings.dictKey) {
        container.wordRepository.observeActiveBookProgress(settings.dictKey)
    }.collectAsState(initial = null)

    val unlearnedCount = bookProgress?.unlearnedCount ?: snapshot.activeBookUnlearnedCount
    val learnedCount = bookProgress?.learnedCount ?: snapshot.activeBookLearnedCount

    var pendingOverlayStartMode by rememberSaveable { mutableStateOf<StudySessionMode?>(null) }
    var notifPromptedOnce by rememberSaveable { mutableStateOf(false) }
    var isStartingSession by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        notifPromptedOnce = true
    }

    fun requestNotificationOnceIfNeeded(notificationGranted: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notificationGranted &&
            !notifPromptedOnce
        ) {
            notifPromptedOnce = true
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val pendingMode = pendingOverlayStartMode
                if (pendingMode != null) {
                    pendingOverlayStartMode = null
                    val perm = PermissionHelper.inspect(context)
                    if (perm.overlayGranted) {
                        requestNotificationOnceIfNeeded(perm.notificationGranted)
                        OverlayWordService.startSafely(context)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun handleSessionButtonClick(targetMode: StudySessionMode) {
        if (snapshot.isOverlayRunning && snapshot.sessionMode == targetMode) {
            OverlayWordService.stop(context)
            return
        }
        if (isStartingSession) return
        isStartingSession = true
        scope.launch {
            try {
                when (container.coordinator.prepareSession(targetMode)) {
                    SessionStartResult.EMPTY_UNLEARNED -> {
                        Toast.makeText(context, "本词书已学完，可点击回顾", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    SessionStartResult.EMPTY_LEARNED -> {
                        Toast.makeText(context, "暂无已学单词", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    SessionStartResult.STARTED -> Unit
                }

                val perm = PermissionHelper.inspect(context)
                if (!perm.overlayGranted) {
                    pendingOverlayStartMode = targetMode
                    runCatching {
                        context.startActivity(PermissionHelper.overlaySettingsIntent(context))
                    }.onFailure {
                        pendingOverlayStartMode = null
                        Toast.makeText(context, "无法打开悬浮窗权限设置", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    requestNotificationOnceIfNeeded(perm.notificationGranted)
                    OverlayWordService.startSafely(context)
                }
            } finally {
                isStartingSession = false
            }
        }
    }

    val avatarInitial = remember(settings.userNickname) {
        val trimmed = settings.userNickname.trim()
        if (trimmed.isNotEmpty() && trimmed != "背单词") {
            val cp = trimmed.codePointAt(0)
            String(Character.toChars(cp)).uppercase()
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(1.15f))

            BounceSurface(
                onClick = onNavigateToSearch,
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .height(52.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                pressedScale = 0.97f,
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "搜索单词",
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1.35f))

            val learnActive = snapshot.isOverlayRunning && snapshot.sessionMode == StudySessionMode.LEARN
            StudyModeButton(
                label = "学习",
                count = unlearnedCount,
                active = learnActive,
                onClick = { handleSessionButtonClick(StudySessionMode.LEARN) },
            )

            Spacer(modifier = Modifier.height(14.dp))

            val reviewActive = snapshot.isOverlayRunning && snapshot.sessionMode == StudySessionMode.REVIEW
            StudyModeButton(
                label = "回顾",
                count = learnedCount,
                active = reviewActive,
                onClick = { handleSessionButtonClick(StudySessionMode.REVIEW) },
            )

            Spacer(modifier = Modifier.height(36.dp))
        }

        BounceSurface(
            onClick = onNavigateToSettings,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 20.dp, top = 14.dp)
                .size(42.dp)
                .semantics { contentDescription = "用户设置" },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            pressedScale = 0.93f,
        ) {
            if (avatarInitial != null) {
                Text(
                    text = avatarInitial,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = "用户设置",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@Composable
private fun StudyModeButton(
    label: String,
    count: Int,
    active: Boolean,
    onClick: () -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(durationMillis = 180),
        label = "home_mode_container",
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "home_mode_border",
    )

    BounceSurface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth(0.75f)
            .height(68.dp),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(if (active) 1.5.dp else 1.dp, borderColor),
        pressedScale = 0.96f,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = count.toString(),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (active) {
                    Spacer(modifier = Modifier.width(8.dp))
                    ActivePulseDot(color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
