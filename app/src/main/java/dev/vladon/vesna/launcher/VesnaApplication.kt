package dev.vladon.vesna.launcher

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Process
import android.os.UserManager
import java.io.FileInputStream
import dev.vladon.vesna.launcher.data.FolderDao
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceIconCache
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.HomeRoleChecker
import dev.vladon.vesna.launcher.platform.IconPackResolver
import dev.vladon.vesna.launcher.platform.LauncherAppsAppDiscovery
import dev.vladon.vesna.launcher.platform.PackageChangeMonitor
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.ui.launcherActionSerial
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository
import dev.vladon.vesna.launcher.workspace.WidgetHostManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun isShortcutWorkerProcess(packageName: String, processName: String?): Boolean =
    processName == "$packageName:shortcut_worker"

internal fun isPersonalGestureSerial(context: Context, serial: Long): Boolean {
    if (serial < 0) return false
    return try {
        val users = context.getSystemService(UserManager::class.java) ?: return false
        val current = Process.myUserHandle()
        users.getSerialNumberForUser(current) == serial &&
            users.getUserForSerialNumber(serial) == current &&
            if (Build.VERSION.SDK_INT >= 33) !users.isProfile else users.isSystemUser
    } catch (_: RuntimeException) {
        false
    }
}

internal enum class IconConfigurationRefresh { NONE, ARTWORK, LOCALIZED }
internal fun iconConfigurationRefresh(previous: Configuration, current: Configuration): IconConfigurationRefresh =
    when {
        previous.diff(current) == 0 -> IconConfigurationRefresh.NONE
        previous.locales != current.locales -> IconConfigurationRefresh.LOCALIZED
        else -> IconConfigurationRefresh.ARTWORK
    }

/**
 * Manual dependency graph of the launcher. Deliberately tiny: a DI framework would
 * not pay for itself with this few singletons.
 */
class LauncherGraph(appContext: Context) {

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val gestureTargetStore = GestureTargetStore(
        appContext.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE),
    ) { serial -> isPersonalGestureSerial(appContext, serial) }

    init { WorkspacePreferences(appContext) }

    val database: LauncherDatabase = LauncherDatabase.build(appContext)
    val widgetDao: dev.vladon.vesna.launcher.data.WidgetDao = database.widgetDao()
    internal val drawerGroups = DrawerGroupsStore(appContext)

    val workspaceRepository: WorkspaceRepository =
        WorkspaceRepository(
            dao = database.workspaceItemDao(),
            db = database,
            folderDao = database.folderDao(),
            prefs = appContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
            personalProfileSerial = { appContext.launcherActionSerial() },
            targetStore = gestureTargetStore,
        )

    val widgetHostManager = WidgetHostManager(appContext, widgetDao, workspaceRepository)

    val discovery: AppDiscovery =
        LauncherAppsAppDiscovery(appContext, IconPackResolver(appContext, AppearancePreferences(appContext)))

    val appLauncher: AppLauncher = AppLauncher(appContext)

    val packageChangeMonitor: PackageChangeMonitor = PackageChangeMonitor(appContext)

    val homeRoleChecker: HomeRoleChecker = HomeRoleChecker(appContext)

    val iconCache: WorkspaceIconCache = WorkspaceIconCache(appContext)

    val controller: LauncherController = LauncherController(
        scope = applicationScope,
        discovery = discovery,
        appLauncher = appLauncher,
        workspaceRepository = workspaceRepository,
        widgetDao = widgetDao,
        iconCache = iconCache,
        packageEvents = packageChangeMonitor.events,
    )

    init {
        applicationScope.launch {
            packageChangeMonitor.events.collect { event ->
                if (event is PackageEvent.Removed) {
                    widgetHostManager.providerRemoved(event.packageName, event.userSerial)
                }
            }
        }
    }
}

class VesnaApplication : Application() {

    lateinit var graph: LauncherGraph
        private set
    private lateinit var appConfiguration: Configuration

    internal fun hasLauncherGraph(): Boolean = ::graph.isInitialized

    override fun onCreate() {
        super.onCreate()
        appConfiguration = Configuration(resources.configuration)
        val processName = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            try {
                FileInputStream("/proc/self/cmdline").use { input ->
                    val bytes = ByteArray(256)
                    val count = input.read(bytes)
                    if (count <= 0) null else {
                        val end = bytes.indexOf(0).let { if (it < 0 || it > count) count else it }
                        String(bytes, 0, end, Charsets.UTF_8)
                    }
                }
            } catch (_: java.io.IOException) {
                null
            }
        }
        checkNotNull(processName) { "Unable to determine process name" }
        if (isShortcutWorkerProcess(packageName, processName)) return
        graph = LauncherGraph(this)
        NotificationBadges.init(this)
        // Registered for the whole process lifetime, which is how launchers observe
        // install and uninstall storms without restarting.
        graph.packageChangeMonitor.start()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::graph.isInitialized) return
        val refresh = iconConfigurationRefresh(appConfiguration, newConfig)
        appConfiguration.setTo(newConfig)
        when (refresh) {
            IconConfigurationRefresh.NONE -> Unit
            IconConfigurationRefresh.ARTWORK -> graph.controller.refreshAppArtwork()
            IconConfigurationRefresh.LOCALIZED -> graph.controller.refreshLocalizedApps()
        }
    }

    companion object {
        fun graph(context: Context): LauncherGraph =
            (context.applicationContext as VesnaApplication).graph
    }
}
