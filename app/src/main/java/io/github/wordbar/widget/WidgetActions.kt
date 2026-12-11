package io.github.wordbar.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import io.github.wordbar.WordBarApplication
import io.github.wordbar.model.MasteryStatus

object WidgetActionKeys {
    val WORD_LOWER = ActionParameters.Key<String>("word_lower")
}

private suspend fun withCoordinator(
    context: Context,
    block: suspend (io.github.wordbar.engine.WordPlaybackCoordinator) -> Unit,
) {
    val app = context.applicationContext as? WordBarApplication ?: return
    val coordinator = app.container.coordinator
    coordinator.ensureInitialized()
    block(coordinator)
}

class PrevWordAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { it.prevWord() }
    }
}

class NextWordAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { it.nextWord(recordStudyProgress = true, allowAutoSpeak = true, syncWidgetImmediately = true) }
    }
}

class MarkKnownAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            val word = parameters[WidgetActionKeys.WORD_LOWER]
                ?: coordinator.snapshot.value.currentWord?.wordLower
                ?: return@withCoordinator
            coordinator.markMasteryAndNext(word, MasteryStatus.KNOWN)
        }
    }
}

class MarkUnknownAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            val word = parameters[WidgetActionKeys.WORD_LOWER]
                ?: coordinator.snapshot.value.currentWord?.wordLower
                ?: return@withCoordinator
            coordinator.markMasteryAndNext(word, MasteryStatus.UNKNOWN)
        }
    }
}

class ToggleFavoriteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            val word = parameters[WidgetActionKeys.WORD_LOWER]
                ?: coordinator.snapshot.value.currentWord?.wordLower
                ?: return@withCoordinator
            coordinator.toggleFavorite(word)
        }
    }
}

class SpeakWordAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            coordinator.speakCurrent()
        }
    }
}
