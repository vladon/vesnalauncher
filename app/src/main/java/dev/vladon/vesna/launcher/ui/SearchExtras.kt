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
import android.widget.Toast
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderSetting
import dev.vladon.vesna.launcher.settings.encodeSearchProviderQuery
import dev.vladon.vesna.launcher.settings.searchProviderIcon
import dev.vladon.vesna.launcher.settings.searchProviderLabel
import dev.vladon.vesna.launcher.settings.validSearchProviderTemplate
import java.math.BigDecimal
import java.math.MathContext
import java.net.IDN
import java.net.URI
import java.net.URISyntaxException
import java.text.Normalizer

internal fun directSearchUrl(query: String): String? {
    val explicit = query.startsWith("http://", ignoreCase = true) || query.startsWith("https://", ignoreCase = true)
    // A single bare word is a search, not a web address.
    if (!explicit && !query.startsWith('[') && query.none { it == '.' || it == '\u3002' || it == '\uff0e' || it == '\uff61' }) return null
    fun isControl(character: Char) = character.isISOControl() || Character.getType(character) == Character.FORMAT.toInt()
    if (query.any { it.isWhitespace() || isControl(it) }) return null
    val target = if (explicit) query else "https://$query"
    val uri = try {
        URI(target)
    } catch (_: URISyntaxException) {
        return null
    }
    val authority = uri.rawAuthority ?: return null
    if (uri.rawUserInfo != null || '@' in authority || authority.endsWith(':') ||
        uri.schemeSpecificPart.any(::isControl) || uri.fragment?.any(::isControl) == true
    ) return null
    val server = if (uri.host != null) uri else {
        val separator = authority.lastIndexOf(':')
        val host = if (separator >= 0) authority.substring(0, separator) else authority
        val port = if (separator >= 0) authority.substring(separator) else ""
        try {
            URI("http://${IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)}$port").parseServerAuthority()
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: URISyntaxException) {
            return null
        }
    }
    if (server.host.isNullOrEmpty() || server.port !in -1..65535) return null
    if (explicit) return query
    if (authority.startsWith('[')) return target
    val rawHost = authority.substringBefore(':')
    val asciiHost = try {
        IDN.toASCII(rawHost, IDN.USE_STD3_ASCII_RULES)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (asciiHost.length > 253 || asciiHost.startsWith('.') || asciiHost.endsWith('.') || ".." in asciiHost) return null
    val labels = asciiHost.split('.')
    val originalLabels = if (rawHost.any { it.code > 127 }) {
        Normalizer.normalize(
            rawHost.replace('\u3002', '.').replace('\uff0e', '.').replace('\uff61', '.'),
            Normalizer.Form.NFC,
        ).split('.')
    } else null
    if (labels.size < 2 || (originalLabels != null && labels.size != originalLabels.size) || labels.any { it.isEmpty() }) return null
    for ((index, label) in labels.withIndex()) {
        val original = originalLabels?.get(index)
        val isAce = label.startsWith("xn--", ignoreCase = true)
        val hasUnicode = original?.any { it.code > 127 } == true
        if (isAce || hasUnicode) {
            val decoded = IDN.toUnicode(label)
            if (isAce && decoded.equals(label, ignoreCase = true)) return null
            if (hasUnicode && !Normalizer.normalize(decoded, Normalizer.Form.NFC).equals(original, ignoreCase = true)) return null
        }
    }
    if (labels.all { label -> label.all { it in '0'..'9' } }) {
        if (labels.size != 4 || labels.any { it.length > 3 || (it.length > 1 && it.startsWith('0')) || (it.toIntOrNull() ?: 256) > 255 }) return null
    } else {
        val suffix = labels.last()
        if (!suffix.startsWith("xn--", ignoreCase = true) &&
            (suffix.length < 2 || suffix.any { it !in 'a'..'z' && it !in 'A'..'Z' })
        ) return null
    }
    return "https://$asciiHost${query.substring(rawHost.length)}"
}

internal data class SearchCalculation(
    val exact: String,
    val result: String = exact,
    val unit: SearchUnit? = null,
    val source: String? = null,
    val sourceUnit: SearchUnit? = null,
)

/** Evaluates arithmetic and unit conversions entirely on device. */
internal fun calculateSearch(expression: String): SearchCalculation? {
    if (expression.length > 256) return null
    return try {
        if (expression.any { it.isLetter() }) {
            convertSearchUnits(expression)
        } else {
            val parser = ArithmeticParser(expression)
            val value = parser.parse()
            if (!parser.hasOperation) null else formatSearchValue(value)?.let { SearchCalculation(it) }
        }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

private fun formatSearchValue(value: BigDecimal): String? =
    if (value.toDouble().isFinite()) value.stripTrailingZeros().toPlainString() else null

private val conversionQuery = Regex(
    """\s*([0-9.,+*/()-][0-9.,+*/()\s-]*)(°?\p{L}+)(?:\s+(?:to|in|в)\s+(°?\p{L}+))?\s*""",
    RegexOption.IGNORE_CASE,
)

internal enum class SearchUnit(val symbol: String, val dimension: String, factor: String, vararg val aliases: String) {
    MILLIMETRE("mm", "length", "0.001", "millimeter", "millimeters", "millimetre", "millimetres", "мм"),
    CENTIMETRE("cm", "length", "0.01", "centimeter", "centimeters", "centimetre", "centimetres", "см"),
    METRE("m", "length", "1", "meter", "meters", "metre", "metres", "м", "метр", "метра", "метров", "метры"),
    KILOMETRE("km", "length", "1000", "kilometer", "kilometers", "kilometre", "kilometres", "км", "километр", "километра", "километров", "километры"),
    INCH("in", "length", "0.0254", "inch", "inches", "дюйм", "дюйма", "дюймов", "дюймы"),
    FOOT("ft", "length", "0.3048", "foot", "feet", "фут", "фута", "футов", "футы"),
    YARD("yd", "length", "0.9144", "yard", "yards", "ярд", "ярда", "ярдов", "ярды"),
    MILE("mi", "length", "1609.344", "mile", "miles", "миля", "мили", "миль", "милю"),
    GRAM("g", "mass", "1", "gram", "grams", "г", "грамм", "грамма", "граммов", "граммы"),
    KILOGRAM("kg", "mass", "1000", "kilogram", "kilograms", "кг", "килограмм", "килограмма", "килограммов", "килограммы"),
    OUNCE("oz", "mass", "28.349523125", "ounce", "ounces", "унц", "унция", "унции", "унций", "унцию"),
    POUND("lb", "mass", "453.59237", "lbs", "pound", "pounds", "фунт", "фунта", "фунтов", "фунты"),
    MILLILITRE("mL", "volume", "0.001", "milliliter", "milliliters", "millilitre", "millilitres", "мл"),
    LITRE("L", "volume", "1", "liter", "liters", "litre", "litres", "л", "литр", "литра", "литров", "литры"),
    CELSIUS("°C", "temperature", "1", "c", "celsius", "°с", "с", "цельсия"),
    FAHRENHEIT("°F", "temperature", "1", "f", "fahrenheit", "°ф", "ф", "фаренгейта");

    val scale = BigDecimal(factor)

    val defaultTarget: SearchUnit?
        get() = when (this) {
            MILLIMETRE, CENTIMETRE, YARD -> INCH
            METRE -> FOOT
            KILOMETRE -> MILE
            INCH -> CENTIMETRE
            FOOT -> METRE
            MILE -> KILOMETRE
            GRAM -> OUNCE
            OUNCE -> GRAM
            KILOGRAM -> POUND
            POUND -> KILOGRAM
            CELSIUS -> FAHRENHEIT
            FAHRENHEIT -> CELSIUS
            MILLILITRE, LITRE -> null
        }

    companion object {
        private val byName = buildMap {
            for (unit in SearchUnit.entries) {
                put(unit.symbol.lowercase(), unit)
                for (alias in unit.aliases) put(alias, unit)
            }
        }

        fun resolve(name: String): SearchUnit? {
            val unit = byName[name.lowercase()] ?: return null
            // An uppercase M prefix means mega, not milli.
            if (name.length == 2 && name.startsWith('M') && (unit == MILLIMETRE || unit == MILLILITRE)) return null
            return unit
        }
    }
}

private val tenth = BigDecimal("0.1")
private val threeSignificantDigits = MathContext(3)

private fun BigDecimal.displayQuantity(unit: SearchUnit): String {
    val magnitude = abs()
    val rounding = java.math.RoundingMode.HALF_UP
    val rounded = when {
        unit.dimension == "temperature" -> setScale(0, rounding)
        magnitude >= BigDecimal.TEN -> setScale(2, rounding)
        magnitude >= tenth -> setScale(3, rounding)
        else -> round(threeSignificantDigits)
    }
    return rounded.stripTrailingZeros().toPlainString()
}

private fun convertSearchUnits(expression: String): SearchCalculation? {
    val (number, source, target) = conversionQuery.matchEntire(expression)?.destructured ?: return null
    val from = SearchUnit.resolve(source) ?: return null
    val to = if (target.isNotEmpty()) {
        SearchUnit.resolve(target) ?: return null
    } else {
        from.defaultTarget ?: return null
    }
    if (from == to || from.dimension != to.dimension) return null

    val quantity = number.trim().replace(',', '.')
    val value = quantity.toBigDecimalOrNull() ?: ArithmeticParser(quantity).parse()
    if (!value.toDouble().isFinite()) return null
    val converted = when (from) {
        SearchUnit.CELSIUS -> value * BigDecimal("1.8") + BigDecimal(32)
        SearchUnit.FAHRENHEIT -> (value - BigDecimal(32)).divide(BigDecimal("1.8"), MathContext.DECIMAL64)
        else -> (value * from.scale).divide(to.scale, MathContext.DECIMAL64)
    }
    val exact = formatSearchValue(converted) ?: return null
    return SearchCalculation(
        exact = "$exact ${to.symbol}",
        result = converted.displayQuantity(to),
        unit = to,
        source = value.displayQuantity(from),
        sourceUnit = from,
    )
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

internal fun searchProviderIntent(context: Context, provider: SearchProvider, query: String): Intent? {
    if (query.isBlank() || !searchProviderAvailable(context, provider.component)) return null
    val template = provider.template
    val intent = if (template != null) {
        if (!validSearchProviderTemplate(template)) return null
        searchProviderWebIntent(template, query)
    } else {
        val encoded = Uri.encode(query)
        when (provider.label) {
            R.string.drawer_search_action_web -> if (provider.browser) Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
                else Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
            R.string.drawer_search_action_store -> Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps"))
            R.string.drawer_search_action_maps -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded"))
            else -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
        }
    }
    if (!searchProviderHandles(context, intent, provider.component)) return null
    return intent.setComponent(provider.component)
}

internal fun searchProviderHistoryIntent(context: Context, providerId: String, query: String): Intent? {
    val setting = SearchProviderPreferences(context).load().firstOrNull { it.id == providerId && it.enabled } ?: return null
    val provider = resolveSearchProviders(context, listOf(setting)).singleOrNull() ?: return null
    return searchProviderIntent(context, provider, query)
}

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
    onProviderDispatch: (providerId: String, query: String) -> Unit = { _, _ -> },
    showProviderNotice: Boolean = false,
    launch: (Intent) -> Unit,
): String? {
    container.removeAllViews()
    container.tag = null
    if (query.isBlank()) return null
    val context = container.context
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    val calculation = if (microresultsEnabled) calculateSearch(query) else null
    val parcel = microresultsEnabled && isUpsParcelNumber(query)
    val url = if (microresultsEnabled && calculation == null && !parcel) directSearchUrl(query) else null
    val result = when {
        parcel -> "UPS $query"
        calculation == null -> url
        calculation.unit != null -> {
            val row = SearchConversionView(context)
            val title = row.bind(calculation, textColor)
            container.addView(row)
            title
        }
        else -> {
            val value = calculation.exact
            val label = calculation.displayTitle(context)
            container.addView(TextView(context).apply {
                text = label
                textSize = 18f
                setTextColor(textColor)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                setPadding(dp(24), 0, dp(24), 0)
                contentDescription = context.getString(R.string.search_copy_result, value)
                isFocusable = true
                setOnClickListener {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", value))
                }
            })
            label
        }
    }
    if (url != null || parcel) {
        container.addView(TextView(context).apply {
            if (parcel) {
                val title = requireNotNull(result)
                val detail = context.getString(R.string.search_track_ups)
                setSearchResultLines(title, detail, R.drawable.ic_search_parcel, textColor)
                contentDescription = "$title. $detail"
            } else {
                setSearchResultLines(requireNotNull(url), null, R.drawable.ic_search_web_link, textColor)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                contentDescription = context.getString(R.string.search_open_url, url)
            }
            isFocusable = true
            setOnClickListener {
                if (!isShown || currentQuery() != query || !LauncherSearchPreferences(context).microresultsEnabled) return@setOnClickListener
                val target = if (parcel) {
                    Uri.parse("https://www.ups.com/track").buildUpon().appendQueryParameter("tracknum", query).build()
                } else Uri.parse(requireNotNull(url)).normalizeScheme()
                val intent = Intent(Intent.ACTION_VIEW, target)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                try {
                    launch(intent)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.search_url_unavailable, Toast.LENGTH_SHORT).show()
                } catch (_: SecurityException) {
                    Toast.makeText(context, R.string.search_url_unavailable, Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
    fun addProviderSettingsNotice(message: Int) {
        container.tag = R.string.provider_settings_route
        container.addView(TextView(context).apply {
            text = context.getString(message)
            setTextColor(textColor)
            textSize = 14f
            setPadding(dp(24), dp(8), dp(24), 0)
        })
        container.addView(TextView(context).apply {
            setText(R.string.provider_settings_route)
            contentDescription = context.getString(R.string.provider_settings_route)
            setTextColor(textColor)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPadding(dp(24), 0, dp(24), 0)
            isFocusable = true
            setOnClickListener {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/search"))
                    .setComponent(ComponentName(context, SettingsActivity::class.java))
                try { launch(intent) } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
            }
        })
    }
    if (!external) {
        if (showProviderNotice) addProviderSettingsNotice(R.string.provider_actions_off)
        return result
    }
    val scope = searchProviderScope(context, eligibleSerials())
    val providers = providerCache.providers(scope)
    if (scope == null || scope != searchProviderScope(context, eligibleSerials())) {
        providerCache.invalidate()
        return result
    }
    if (providers.isEmpty()) {
        if (showProviderNotice) addProviderSettingsNotice(R.string.provider_unavailable)
        return result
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
                val intent = searchProviderIntent(context, provider, current) ?: run {
                    invalidateProviders()
                    return@setOnClickListener
                }
                if (!providerCache.contains(searchProviderScope(context, eligibleSerials()), provider) ||
                    !searchProviderAvailable(context, provider.component)
                ) {
                    invalidateProviders()
                    return@setOnClickListener
                }
                try {
                    launch(intent)
                    onProviderDispatch(provider.id, current)
                } catch (_: ActivityNotFoundException) {
                    invalidateProviders()
                } catch (_: SecurityException) {
                    invalidateProviders()
                }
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
    return result
}
