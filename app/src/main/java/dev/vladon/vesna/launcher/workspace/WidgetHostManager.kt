package dev.vladon.vesna.launcher.workspace

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import dev.vladon.vesna.launcher.ui.PendingWidgetStore
import android.util.AtomicFile
import android.view.View
import dev.vladon.vesna.launcher.data.WidgetDao
import dev.vladon.vesna.launcher.data.WidgetEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal enum class WidgetPlacementPhase { BIND, CONFIGURE, READY }

internal data class PendingWidgetPlacement(
    val token: String,
    val appWidgetId: Int,
    val providerPackage: String,
    val providerClass: String,
    val pageId: Long,
    val cell: Int,
    val spanX: Int,
    val spanY: Int,
    val userSerial: Long,
    val grid: GridCanvas,
    val phase: WidgetPlacementPhase,
    val replacement: WidgetEntity? = null,
) {
    val provider: ComponentName get() = ComponentName(providerPackage, providerClass)
    fun row() = WidgetEntity(
        appWidgetId = appWidgetId, providerPackage = providerPackage, providerClass = providerClass,
        pageId = pageId, cellIndex = cell, spanX = spanX, spanY = spanY,
        userSerial = userSerial, ownerToken = token,
    )
}

/** Owns one platform host and its install-local, non-backed-up ownership ledger. */
class WidgetHostManager(
    context: Context,
    private val widgetDao: WidgetDao,
    private val repository: WorkspaceRepository? = null,
    private val hostId: Int = HOST_ID,
    private val stateName: String = "widget-host-local",
) {
    companion object {
        const val HOST_ID = 1108
        private val installLock = Any()
        private const val PENDING = "pending"
        private const val PROTECTED = "protected"

        @Suppress("DEPRECATION")
        internal fun updateSize(view: AppWidgetHostView, widthPx: Int, heightPx: Int) {
            val density = view.resources.displayMetrics.density
            val width = widthPx / density
            val height = heightPx / density
            if (Build.VERSION.SDK_INT >= 31) {
                view.updateAppWidgetSize(Bundle(), listOf(SizeF(width, height)))
            } else {
                val clampedWidth = width.toInt().coerceAtLeast(((view.paddingLeft + view.paddingRight) / density).toInt())
                val clampedHeight = height.toInt().coerceAtLeast(((view.paddingTop + view.paddingBottom) / density).toInt())
                view.updateAppWidgetSize(null, clampedWidth, clampedHeight, clampedWidth, clampedHeight)
            }
        }
    }

    private val appContext = context.applicationContext
    private val state = appContext.getSharedPreferences(stateName, Context.MODE_PRIVATE)
    private val installId: String = synchronized(installLock) {
        val file = AtomicFile(File(appContext.noBackupFilesDir, "widget-install-id"))
        if (file.baseFile.exists()) {
            file.openRead().bufferedReader().use { it.readText() }.trim().also { require(it.isNotEmpty()) }
        } else {
            val id = UUID.randomUUID().toString()
            val stream = file.startWrite()
            try {
                stream.write(id.toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            id
        }
    }
    private val mutex = Mutex()
    private val pendingRemovals = mutableSetOf<Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val attachedViews = linkedMapOf<AppWidgetHostView, WidgetEntity>()
    private val providersChangedListeners = mutableSetOf<() -> Unit>()
    private var viewBeingRegistered: AppWidgetHostView? = null
    private var viewsRefreshScheduled = false
    private inner class LifecycleAppWidgetHost : AppWidgetHost(appContext, hostId) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo): AppWidgetHostView =
            viewBeingRegistered ?: super.onCreateView(context, appWidgetId, appWidget)

        fun clearHostViews() = clearViews()

        override fun onProvidersChanged() {
            super.onProvidersChanged()
            refreshHostViews()
            providersChangedListeners.toList().forEach { listener -> if (listener in providersChangedListeners) listener() }
        }

        override fun onAppWidgetRemoved(appWidgetId: Int) {
            super.onAppWidgetRemoved(appWidgetId)
            scope.launch { reconcile() }
        }
    }
    private val host: LifecycleAppWidgetHost = LifecycleAppWidgetHost()
    private val manager = AppWidgetManager.getInstance(appContext)

    init {
        pending()?.takeIf { !it.token.startsWith("$installId:") }?.let {
            val protected = state.getStringSet(PROTECTED, emptySet()).orEmpty() + it.appWidgetId.toString()
            check(state.edit().putStringSet(PROTECTED, protected).remove(PENDING)
                .remove(ownerKey(it.appWidgetId)).remove(providerKey(it.appWidgetId))
                .remove(userKey(it.appWidgetId)).commit())
        }
    }

    fun startListening() = host.startListening()
    fun stopListening() = host.stopListening()
    internal fun host(): AppWidgetHost = host
    internal fun addProvidersChangedListener(listener: () -> Unit) { providersChangedListeners.add(listener) }
    internal fun removeProvidersChangedListener(listener: () -> Unit) { providersChangedListeners.remove(listener) }

    private fun ownerKey(id: Int) = "owner:$id"
    private fun providerKey(id: Int) = "provider:$id"
    private fun userKey(id: Int) = "user:$id"

    private fun protectLegacyPending(): Boolean {
        val file = File(appContext.noBackupFilesDir, "pending_widget.json")
        if (!file.exists() && !File(file.path + ".bak").exists()) return true
        val store = PendingWidgetStore(appContext)
        val legacy = store.read() ?: return false
        val protected = state.getStringSet(PROTECTED, emptySet()).orEmpty() + legacy.id.toString()
        if (!state.edit().putStringSet(PROTECTED, protected).commit()) return false
        store.write(null)
        return true
    }
    internal fun owns(widget: WidgetEntity): Boolean =
        widget.ownerToken != null && widget.ownerToken.startsWith("$installId:") &&
            state.getString(ownerKey(widget.appWidgetId), null) == widget.ownerToken

    internal fun providerInfo(pending: PendingWidgetPlacement): AppWidgetProviderInfo? =
        manager.getAppWidgetInfo(pending.appWidgetId)?.takeIf {
            it.provider == pending.provider &&
                appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(it.profile) == pending.userSerial
        }

    internal fun isQuarantined(widget: WidgetEntity): Boolean {
        if (!owns(widget)) return true
        val info = manager.getAppWidgetInfo(widget.appWidgetId)
        return info != null && (info.provider != ComponentName(widget.providerPackage, widget.providerClass) ||
            appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(info.profile) != widget.userSerial)
    }

    private fun widgetInfo(widget: WidgetEntity): AppWidgetProviderInfo? {
        if (!owns(widget)) return null
        val info = manager.getAppWidgetInfo(widget.appWidgetId) ?: return null
        return info.takeIf {
            it.provider == ComponentName(widget.providerPackage, widget.providerClass) &&
                appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(it.profile) == widget.userSerial
        }
    }

    internal fun canAttach(widget: WidgetEntity): Boolean = widgetInfo(widget) != null

    internal fun startConfiguration(activity: android.app.Activity, widget: WidgetEntity, requestCode: Int): Boolean {
        if (widgetInfo(widget) == null) return false
        host.startAppWidgetConfigureActivityForResult(activity, widget.appWidgetId, 0, requestCode, null)
        return true
    }

    internal fun startPendingConfiguration(activity: android.app.Activity, operation: PendingWidgetPlacement, requestCode: Int): Boolean {
        if (pending() != operation || operation.phase != WidgetPlacementPhase.CONFIGURE ||
            !owns(operation.row()) || providerInfo(operation) == null
        ) return false
        host.startAppWidgetConfigureActivityForResult(activity, operation.appWidgetId, 0, requestCode, null)
        return true
    }

    internal fun createHostView(widget: WidgetEntity): View? {
        val info = widgetInfo(widget) ?: return null
        val view = AppWidgetHostView(appContext)
        view.setAppWidget(widget.appWidgetId, info)
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                attachedViews[view] = widget
                if (!viewsRefreshScheduled) registerHostView(view, widget)
            }

            override fun onViewDetachedFromWindow(v: View) {
                attachedViews.remove(view)
                refreshHostViews()
            }
        })
        return view
    }

    private fun registerHostView(view: AppWidgetHostView, widget: WidgetEntity) {
        val info = widgetInfo(widget) ?: return
        viewBeingRegistered = view
        try {
            host.createView(appContext, widget.appWidgetId, info)
        } finally {
            viewBeingRegistered = null
        }
    }

    private fun refreshHostViews() {
        // The platform holds strong view references; clearing them does not delete bindings.
        host.clearHostViews()
        if (viewsRefreshScheduled) return
        viewsRefreshScheduled = true
        scope.launch(Dispatchers.Main) {
            viewsRefreshScheduled = false
            for ((view, widget) in attachedViews) registerHostView(view, widget)
        }
    }

    internal fun pending(): PendingWidgetPlacement? {
        val text = state.getString(PENDING, null) ?: return null
        return try {
            val json = JSONObject(text)
            val replacement = json.optJSONObject("replacement")?.let {
                WidgetEntity(
                    id = it.getLong("id"), appWidgetId = it.getInt("appWidgetId"),
                    providerPackage = it.getString("providerPackage"), providerClass = it.getString("providerClass"),
                    pageId = it.getLong("pageId"), cellIndex = it.getInt("cell"), spanX = it.getInt("spanX"),
                    spanY = it.getInt("spanY"), userSerial = it.getLong("userSerial"),
                    ownerToken = if (it.isNull("ownerToken")) null else it.getString("ownerToken"),
                )
            }
            PendingWidgetPlacement(
                token = json.getString("token"), appWidgetId = json.getInt("appWidgetId"),
                providerPackage = json.getString("providerPackage"), providerClass = json.getString("providerClass"),
                pageId = json.getLong("pageId"), cell = json.getInt("cell"), spanX = json.getInt("spanX"),
                spanY = json.getInt("spanY"), userSerial = json.getLong("userSerial"),
                grid = GridCanvas(json.getInt("gridColumns"), json.getInt("gridRows"), json.optBoolean("gridSubgrid", false)),
                phase = WidgetPlacementPhase.valueOf(json.getString("phase")), replacement = replacement,
            )
        } catch (_: org.json.JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun encode(pending: PendingWidgetPlacement): String {
        val json = JSONObject().put("token", pending.token).put("appWidgetId", pending.appWidgetId)
            .put("providerPackage", pending.providerPackage).put("providerClass", pending.providerClass)
            .put("pageId", pending.pageId).put("cell", pending.cell).put("spanX", pending.spanX)
            .put("spanY", pending.spanY).put("userSerial", pending.userSerial).put("phase", pending.phase.name)
            .put("gridColumns", pending.grid.columns).put("gridRows", pending.grid.rows)
            .put("gridSubgrid", pending.grid.subgrid)
        pending.replacement?.let {
            json.put("replacement", JSONObject().put("id", it.id).put("appWidgetId", it.appWidgetId)
                .put("providerPackage", it.providerPackage).put("providerClass", it.providerClass)
                .put("pageId", it.pageId).put("cell", it.cellIndex).put("spanX", it.spanX)
                .put("spanY", it.spanY).put("userSerial", it.userSerial)
                .put("ownerToken", it.ownerToken ?: JSONObject.NULL))
        }
        return json.toString()
    }

    internal suspend fun begin(
        provider: ComponentName, pageId: Long, cell: Int, spanX: Int, spanY: Int, userSerial: Long,
        replacement: WidgetEntity? = null,
        grid: GridCanvas = GridCanvas.DEFAULT,
    ): PendingWidgetPlacement? = mutex.withLock {
        if (!protectLegacyPending()) return@withLock null
        if (state.contains(PENDING)) return@withLock null
        val id = host.allocateAppWidgetId()
        val pending = PendingWidgetPlacement(
            "$installId:${UUID.randomUUID()}", id, provider.packageName, provider.className,
            pageId, cell, spanX, spanY, userSerial, grid, WidgetPlacementPhase.BIND, replacement,
        )
        if (!state.edit().putString(ownerKey(id), pending.token).putString(PENDING, encode(pending))
                .putString(providerKey(id), provider.flattenToString()).putLong(userKey(id), userSerial).commit()) {
            host.deleteAppWidgetId(id)
            return@withLock null
        }
        pending
    }

    internal suspend fun advance(token: String, expected: WidgetPlacementPhase, next: WidgetPlacementPhase): PendingWidgetPlacement? =
        mutex.withLock {
            val current = pending()?.takeIf { it.token == token && it.phase == expected } ?: return@withLock null
            if (isQuarantined(current.row())) return@withLock null
            val updated = current.copy(phase = next)
            if (state.edit().putString(PENDING, encode(updated)).commit()) updated else null
        }

    internal suspend fun cancel(token: String) = mutex.withLock {
        val current = pending()?.takeIf { it.token == token } ?: return@withLock
        val committed = widgetDao.all().any { it.appWidgetId == current.appWidgetId && it.ownerToken == token }
        val quarantined = isQuarantined(current.row())
        if (quarantined && !protectUnverified(current.row())) return@withLock
        val edit = state.edit().remove(PENDING)
        if (!committed && !quarantined) {
            edit.remove(ownerKey(current.appWidgetId)).remove(providerKey(current.appWidgetId))
                .remove(userKey(current.appWidgetId))
        }
        if (edit.commit() && !committed && !quarantined) host.deleteAppWidgetId(current.appWidgetId)
    }

    internal suspend fun complete(token: String): Boolean = mutex.withLock {
        val current = pending()?.takeIf { it.token == token && it.phase == WidgetPlacementPhase.READY } ?: return@withLock false
        if (isQuarantined(current.row())) return@withLock false
        if (widgetDao.all().any { it.appWidgetId == current.appWidgetId && it.ownerToken == token }) {
            if (repository == null) return@withLock false
            state.edit().remove(PENDING).commit()
            return@withLock true
        }
        val replacement = current.replacement
        val repo = repository
        val committed = repo != null && (replacement == null || protectUnverified(replacement)) &&
            repo.commitWidget(current.row(), replacement, current.grid)
        if (committed) {
            state.edit().remove(PENDING).commit()
        } else {
            if (isQuarantined(current.row())) {
                if (protectUnverified(current.row())) state.edit().remove(PENDING).commit()
            } else if (state.edit().remove(PENDING).remove(ownerKey(current.appWidgetId))
                    .remove(providerKey(current.appWidgetId)).remove(userKey(current.appWidgetId)).commit()) {
                host.deleteAppWidgetId(current.appWidgetId)
            }
        }
        committed
    }

    /** Preserve unverified host IDs even after the corresponding row is explicitly removed. */
    internal fun protectUnverified(widget: WidgetEntity): Boolean {
        if (!isQuarantined(widget)) return true
        val protected = state.getStringSet(PROTECTED, emptySet()).orEmpty() + widget.appWidgetId.toString()
        return state.edit().putStringSet(PROTECTED, protected).commit()
    }

    internal fun release(widget: WidgetEntity) {
        if (!owns(widget)) return
        val info = manager.getAppWidgetInfo(widget.appWidgetId)
        if (info != null && (info.provider != ComponentName(widget.providerPackage, widget.providerClass) ||
            appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(info.profile) != widget.userSerial)) return
        if (state.edit().remove(ownerKey(widget.appWidgetId)).remove(providerKey(widget.appWidgetId))
                .remove(userKey(widget.appWidgetId)).commit()) host.deleteAppWidgetId(widget.appWidgetId)
    }

    suspend fun reconcile() = mutex.withLock {
        if (!protectLegacyPending()) return@withLock
        val rows = widgetDao.all()
        val current = pending()
        if (state.contains(PENDING) && current == null) return@withLock
        if (current != null && rows.any { it.appWidgetId == current.appWidgetId && it.ownerToken == current.token }) {
            state.edit().remove(PENDING).commit()
        }
        val hostIds = host.appWidgetIds.toSet()
        val protected = state.getStringSet(PROTECTED, emptySet()).orEmpty().filterTo(mutableSetOf()) {
            it.toIntOrNull() in hostIds
        }
        val retained = rows.mapTo(mutableSetOf()) { it.appWidgetId }
        current?.let { retained.add(it.appWidgetId) }
        retained.addAll(pendingRemovals)
        protected.mapNotNullTo(retained) { it.toIntOrNull() }
        for (id in hostIds - retained) {
            val owner = state.getString(ownerKey(id), null) ?: continue
            if (!owner.startsWith("$installId:")) continue
            val provider = state.getString(providerKey(id), null)?.let { ComponentName.unflattenFromString(it) } ?: continue
            if (!state.contains(userKey(id))) continue
            val user = state.getLong(userKey(id), -1L)
            val info = manager.getAppWidgetInfo(id)
            if (info != null && (info.provider != provider ||
                appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(info.profile) != user)) continue
            if (state.edit().remove(ownerKey(id)).remove(providerKey(id)).remove(userKey(id)).commit()) {
                host.deleteAppWidgetId(id)
            }
        }
        state.edit().putStringSet(PROTECTED, protected).commit()
        for (row in rows) {
            if (owns(row) && row.appWidgetId !in hostIds && removeConfirmed(row)) {
                state.edit().remove(ownerKey(row.appWidgetId)).remove(providerKey(row.appWidgetId))
                    .remove(userKey(row.appWidgetId)).commit()
            }
        }
    }

    internal suspend fun remove(widget: WidgetEntity): Boolean = mutex.withLock {
        val repo = repository ?: return@withLock false
        if (!protectUnverified(widget) || !repo.removeWidget(widget)) return@withLock false
        pendingRemovals.add(widget.appWidgetId)
        true
    }

    internal suspend fun finishRemoval(widget: WidgetEntity, undo: Boolean): Boolean = mutex.withLock {
        val restored = try {
            undo && (!owns(widget) || widget.appWidgetId in host.appWidgetIds) &&
                repository?.restoreWidget(widget) == true
        } finally {
            repository?.finishWidgetUndo(widget)
        }
        pendingRemovals.remove(widget.appWidgetId)
        if (!restored) release(widget)
        restored
    }

    internal suspend fun providerRemoved(packageName: String, userSerial: Long) = mutex.withLock {
        for (row in widgetDao.all()) {
            if (row.providerPackage != packageName || row.userSerial != userSerial || !owns(row)) continue
            val info = manager.getAppWidgetInfo(row.appWidgetId)
            if (info != null && (info.provider != ComponentName(row.providerPackage, row.providerClass) ||
                appContext.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(info.profile) != row.userSerial)) continue
            if (removeConfirmed(row) && state.edit().remove(ownerKey(row.appWidgetId)).remove(providerKey(row.appWidgetId))
                    .remove(userKey(row.appWidgetId)).commit()) {
                host.deleteAppWidgetId(row.appWidgetId)
            }
        }
    }

    private suspend fun removeConfirmed(row: WidgetEntity): Boolean =
        repository?.removeConfirmedWidget(row) ?: run {
            widgetDao.deleteById(row.id)
            true
        }
}
