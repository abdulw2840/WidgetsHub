package com.widgetshub.app.widgets

import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Serialized background dispatcher for Canvas bitmap rendering and AppWidgetManager IPC.
 * Keeps UI/Main thread completely responsive and ensures animation frames commit in order.
 */
object WidgetRenderExecutor {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "WidgetsHub-Render").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY + 1
        }
    }

    val dispatcher: ExecutorCoroutineDispatcher = executor.asCoroutineDispatcher()
    private val appRenderScope = CoroutineScope(SupervisorJob() + dispatcher)

    suspend inline fun <T> runRender(crossinline block: () -> T): T =
        withContext(dispatcher) { block() }

    fun launchRender(block: () -> Unit) {
        appRenderScope.launch {
            runCatching { block() }
        }
    }
}
