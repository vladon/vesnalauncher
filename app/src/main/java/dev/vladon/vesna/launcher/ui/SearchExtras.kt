package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.os.UserManager
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderSetting
import dev.vladon.vesna.launcher.settings.encodeSearchProviderQuery
import dev.vladon.vesna.launcher.settings.searchProviderIcon
import dev.vladon.vesna.launcher.settings.searchProviderLabel
import dev.vladon.vesna.launcher.settings.validSearchProviderTemplate
import java.math.BigDecimal
import java.math.MathContext

/** Evaluates only arithmetic, never code or a remote query. */
internal fun calculateSearch(expression: String): String? {
    if (expression.length > 256) return null
    return try {
        val parser = ArithmeticParser(expression)
        val value = parser.parse()
        if (!parser.hasOperation || !value.toDouble().isFinite()) null
        else value.stripTrailingZeros().toPlainString()
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

private class ArithmeticParser(private val text: String) {
    private var index = 0
    private var depth = 0
    var hasOperation = false
        private set
    private val math = MathContext.DECIMAL64

    private fun checked(value: BigDecimal): BigDecimal { require(value.toDouble().isFinite()); return value }

    fun parse(): BigDecimal {
        val result = sum()
        whitespace()
        require(index == text.length)
        return result
    }

    private fun sum(): BigDecimal {
        var value = product()
        while (true) {
            value = when {
                take('+') -> { hasOperation = true; checked(value.add(product(), math)) }
                take('-') -> { hasOperation = true; checked(value.subtract(product(), math)) }
                else -> return value
            }
        }
    }

    private fun product(): BigDecimal {
        var value = primary()
        while (true) {
            value = when {
                take('*') -> { hasOperation = true; checked(value.multiply(primary(), math)) }
                take('/') -> { hasOperation = true; checked(value.divide(primary(), math)) }
                else -> return value
            }
        }
    }

    private fun primary(): BigDecimal {
        require(++depth <= 32)
        try {
            if (take('+')) return primary()
            if (take('-')) { hasOperation = true; return primary().negate() }
            if (take('(')) {
                val value = sum()
                require(take(')'))
                return value
            }
            whitespace()
            val start = index
            while (index < text.length && (text[index] in '0'..'9' || text[index] == '.')) index++
            require(index > start)
            return checked(BigDecimal(text.substring(start, index), math))
        } finally {
            depth--
        }
    }

    private fun whitespace() { while (index < text.length && text[index].isWhitespace()) index++ }
    private fun take(char: Char): Boolean {
        whitespace()
        if (index >= text.length || text[index] != char) return false
        index++
        return true
    }
}

internal fun EditText.applySearchKeyboardPrivacy(enabled: Boolean) {
    val updated = if (enabled) imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        else imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
    if (updated == imeOptions) return
    imeOptions = updated
    if (isAttachedToWindow && hasFocus()) {
        context.getSystemService(InputMethodManager::class.java)?.restartInput(this)
    }
}

internal data class SearchProvider(
    val label: Int,
    val component: ComponentName,
    val browser: Boolean,
    val icon: Drawable,
    val id: String = "",
    val customName: String? = null,
    val template: String? = null,
)

internal data class SearchProviderScope(
    val revision: Long,
    val locales: String,
    val density: Int,
    val eligible: Set<Long>,
    val settings: String? = null,
)

internal class SearchProviderCache(private val resolve: () -> List<SearchProvider>) {
    constructor(context: Context) : this({ resolveSearchProviders(context) })

    private var scope: SearchProviderScope? = null
    private var entries = emptyList<SearchProvider>()

    fun invalidate() {
        scope = null
        entries = emptyList()
    }

    fun providers(current: SearchProviderScope?): List<SearchProvider> {
        if (current == null) {
            invalidate()
            return emptyList()
        }
        if (current != scope) {
            entries = resolve()
            scope = current.copy(eligible = current.eligible.toSet())
        }
        return entries
    }

    fun contains(current: SearchProviderScope?, entry: SearchProvider): Boolean =
        current != null && scope == current && entries.any { it === entry }
}

private fun searchProviderScope(context: Context, eligible: Set<Long>): SearchProviderScope? {
    return try {
        val users = context.getSystemService(UserManager::class.java) ?: return null
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return null
        val user = Process.myUserHandle()
        val serial = users.getSerialNumberForUser(user)
        if (serial < 0 || serial !in eligible || !users.isUserUnlocked(user) ||
            users.isQuietModeEnabled(user) || keyguard.isDeviceLocked
        ) return null
        SearchProviderScope(
            VesnaApplication.graph(context).packageChangeMonitor.revision.value,
            context.resources.configuration.locales.toLanguageTags(),
            context.resources.displayMetrics.densityDpi,
            eligible,
            SearchProviderPreferences(context).token,
        )
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}

private fun searchProviderAvailable(context: Context, component: ComponentName): Boolean = try {
    val info = context.packageManager.getActivityInfo(component, 0)
    info.enabled && info.applicationInfo.enabled && info.exported &&
        (info.permission == null || context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
} catch (_: PackageManager.NameNotFoundException) {
    false
} catch (_: SecurityException) {
    false
} catch (_: IllegalStateException) {
    false
}

private fun searchProviderHandles(context: Context, intent: Intent, component: ComponentName): Boolean = try {
    context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any {
        val info = it.activityInfo
        info != null && info.packageName == component.packageName && info.name == component.className
    }
} catch (_: SecurityException) {
    false
} catch (_: IllegalStateException) {
    false
}

internal fun builtinSearchProviderTemplate(id: String): String? = when (id) {
    "wikipedia" -> "https://en.wikipedia.org/w/index.php?search=%s"
    "google_web", "web" -> "https://www.google.com/search?q=%s"
    "duckduckgo" -> "https://duckduckgo.com/?q=%s"
    "youtube_music" -> "https://music.youtube.com/search?q=%s"
    "store" -> "https://play.google.com/store/search?q=%s&c=apps"
    "maps" -> "https://www.google.com/maps/search/?api=1&query=%s"
    "videos" -> "https://www.youtube.com/results?search_query=%s"
    else -> null
}

internal fun searchProviderWebIntent(template: String, query: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(template.replace("%s", encodeSearchProviderQuery(query))).normalizeScheme())
        .addCategory(Intent.CATEGORY_BROWSABLE)

internal fun resolveSearchProviders(
    context: Context,
    settings: List<SearchProviderSetting> = SearchProviderPreferences(context).load(),
    includeDisabled: Boolean = false,
): List<SearchProvider> = try {
    val pm = context.packageManager
    val probes = mapOf(
        "web" to Triple(R.string.drawer_search_action_web, "com.google.android.googlequicksearchbox", Intent(Intent.ACTION_WEB_SEARCH)),
        "store" to Triple(R.string.drawer_search_action_store, "com.android.vending", Intent(Intent.ACTION_VIEW, Uri.parse("market://search?c=apps"))),
        "maps" to Triple(R.string.drawer_search_action_maps, "com.google.android.apps.maps", Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))),
        "videos" to Triple(R.string.drawer_search_action_videos, "com.google.android.youtube", Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results"))),
    )
    fun resolve(intent: Intent): Pair<ComponentName, Drawable>? =
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).asSequence().mapNotNull { activity ->
            val info = activity.activityInfo ?: return@mapNotNull null
            if (!info.enabled || !info.applicationInfo.enabled || !info.exported ||
                (info.permission != null && context.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
            ) return@mapNotNull null
            val icon = try { activity.loadIcon(pm) } catch (_: RuntimeException) { return@mapNotNull null }
            ComponentName(info.packageName, info.name) to icon
        }.firstOrNull()
    settings.mapNotNull { setting ->
        if (!includeDisabled && !setting.enabled) return@mapNotNull null
        val builtin = probes[setting.id]
        val iconId = searchProviderIcon(setting.id)
        fun providerIcon(resolvedIcon: Drawable): Drawable =
            if (iconId != 0) context.getDrawable(iconId) ?: resolvedIcon else resolvedIcon
        if (builtin != null) {
            val (label, packageName, probe) = builtin
            probe.setPackage(packageName)
            val direct = resolve(probe)
            if (direct != null) {
                val (component, icon) = direct
                SearchProvider(label, component, false, providerIcon(icon), setting.id)
            } else {
                val template = builtinSearchProviderTemplate(setting.id) ?: return@mapNotNull null
                resolve(searchProviderWebIntent(template, "vesna-query"))?.let { (component, icon) ->
                    SearchProvider(label, component, false, providerIcon(icon), setting.id, template = template)
                }
            }
        } else {
            val template = setting.template ?: builtinSearchProviderTemplate(setting.id) ?: return@mapNotNull null
            if (!validSearchProviderTemplate(template)) return@mapNotNull null
            resolve(searchProviderWebIntent(template, "vesna-query"))?.let { (component, icon) ->
                SearchProvider(if (setting.template != null) 0 else searchProviderLabel(setting.id), component, false, providerIcon(icon), setting.id, setting.name, template)
            }
        }
    }
} catch (_: SecurityException) {
    emptyList()
} catch (_: IllegalStateException) {
    emptyList()
}

/** Populates local results; provider intents contain the query only after an explicit tap. */
internal fun populateSearchExtras(
    container: LinearLayout,
    query: String,
    external: Boolean,
    microresultsEnabled: Boolean,
    textColor: Int,
    providerCache: SearchProviderCache,
    eligibleSerials: () -> Set<Long>,
    currentQuery: () -> String,
    onProvidersInvalidated: () -> Unit,
    launch: (Intent) -> Unit,
): Boolean {
    container.removeAllViews()
    if (query.isBlank()) return false
    val context = container.context
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    val result = if (microresultsEnabled) calculateSearch(query) else null
    if (result != null) {
        container.addView(TextView(context).apply {
            text = "= $result"
            textSize = 18f
            setTextColor(textColor)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPadding(dp(24), 0, dp(24), 0)
            contentDescription = context.getString(R.string.search_copy_result, result)
            isFocusable = true
            setOnClickListener {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", result))
            }
        })
    }
    if (!external) return result != null
    val scope = searchProviderScope(context, eligibleSerials())
    val providers = providerCache.providers(scope)
    if (scope == null || scope != searchProviderScope(context, eligibleSerials())) {
        providerCache.invalidate()
        return result != null
    }
    val icons = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    fun invalidateProviders() {
        container.removeAllViews()
        providerCache.invalidate()
        onProvidersInvalidated()
    }
    for (provider in providers) {
        val image = ImageView(context).apply {
            setImageDrawable(provider.icon.constantState?.newDrawable(resources)?.mutate() ?: provider.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val customName = provider.customName
        val target: View = if (customName != null) {
            image.apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = dp(56)
                minimumHeight = dp(56)
                addView(image, LinearLayout.LayoutParams(dp(40), dp(38)))
                addView(TextView(context).apply {
                    text = customName
                    textSize = 11f
                    setTextColor(textColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(4), 0, dp(4), 0)
                    maxWidth = dp(112)
                    setSingleLine(true)
                    ellipsize = TextUtils.TruncateAt.END
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }
        } else {
            image.apply { setPadding(dp(12), dp(12), dp(12), dp(12)) }
        }
        target.apply {
            contentDescription = provider.customName ?: context.getString(provider.label)
            isFocusable = true
            setOnClickListener {
                if (!isShown) return@setOnClickListener
                if (!providerCache.contains(searchProviderScope(context, eligibleSerials()), provider) ||
                    !searchProviderAvailable(context, provider.component)
                ) {
                    invalidateProviders()
                    return@setOnClickListener
                }
                val current = currentQuery()
                if (current.isBlank()) return@setOnClickListener
                val template = provider.template
                val intent = if (template != null) {
                    if (!validSearchProviderTemplate(template)) {
                        invalidateProviders()
                        return@setOnClickListener
                    }
                    val customIntent = searchProviderWebIntent(template, current)
                    if (!searchProviderHandles(context, customIntent, provider.component)) {
                        invalidateProviders()
                        return@setOnClickListener
                    }
                    customIntent
                } else {
                    val encoded = Uri.encode(current)
                    when (provider.label) {
                        R.string.drawer_search_action_web -> if (provider.browser) Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
                            else Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, current)
                        R.string.drawer_search_action_store -> Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps"))
                        R.string.drawer_search_action_maps -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded"))
                        else -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
                    }
                }
                if (!providerCache.contains(searchProviderScope(context, eligibleSerials()), provider) ||
                    !searchProviderAvailable(context, provider.component)
                ) {
                    invalidateProviders()
                    return@setOnClickListener
                }
                intent.setComponent(provider.component)
                try { launch(intent) } catch (_: ActivityNotFoundException) { invalidateProviders() } catch (_: SecurityException) { invalidateProviders() }
            }
        }
        val targetSize = if (customName != null) LinearLayout.LayoutParams.WRAP_CONTENT else dp(56)
        icons.addView(target, LinearLayout.LayoutParams(targetSize, targetSize))
    }
    if (icons.childCount > 0) {
        container.addView(TextView(context).apply {
            setText(R.string.search_with)
            setTextColor(textColor)
            textSize = 16f
            setPadding(dp(24), dp(8), dp(24), 0)
        })
        container.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(icons)
        })
    }
    return result != null
}
