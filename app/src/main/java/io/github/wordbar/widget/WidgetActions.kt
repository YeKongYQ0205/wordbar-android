package io.github.wordbar.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import io.github.wordbar.WordBarApplication
import io.github.wordbar.model.MasteryStatus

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
        withCoordinator(context) { it.nextWord(countAsShown = true) }
    }
}

class MarkKnownAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            val word = coordinator.snapshot.value.currentWord?.wordLower ?: return@withCoordinator
            coordinator.markMastery(word, MasteryStatus.KNOWN)
            coordinator.nextWord(countAsShown = true)
        }
    }
}

class ToggleFavoriteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withCoordinator(context) { coordinator ->
            val word = coordinator.snapshot.value.currentWord?.wordLower ?: return@withCoordinator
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
