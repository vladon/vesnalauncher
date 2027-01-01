package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import org.json.JSONArray
import org.json.JSONException
import java.io.FileNotFoundException
import java.io.IOException

internal enum class FeedImageCollection(
    val preferenceKey: String,
    val titleRes: Int,
    val itemLabelRes: Int,
    val openLabelRes: Int,
    val addLabelRes: Int,
) {
    PHOTOS("photos", R.string.feed_images_photos, R.string.feed_image_photo_item, R.string.feed_image_open_photo, R.string.feed_image_add_photos),
    SCREENSHOTS("screenshots", R.string.feed_images_screenshots, R.string.feed_image_screenshot_item, R.string.feed_image_open_screenshot, R.string.feed_image_add_screenshots),
}

internal data class FeedImageAddResult(val added: Int, val rejected: Int, val saved: Boolean)

internal class FeedImageSelections(
    private val preferences: SharedPreferences,
    private val isImage: (Uri) -> Boolean,
    private val takeGrant: (Uri) -> Boolean,
    private val releaseGrant: (Uri) -> Unit,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("feed_image_selections", Context.MODE_PRIVATE),
        { uri -> context.contentResolver.getType(uri)?.startsWith("image/") == true },
        { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        },
        { uri ->
            try {
                context.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                Unit
            } catch (_: IllegalArgumentException) {
                Unit
            }
        },
    )

    fun add(collection: FeedImageCollection, selected: List<Uri>): FeedImageAddResult = synchronized(preferences) {
        val old = load(collection)
        val accepted = mutableListOf<Uri>()
        var rejected = 0
        for (uri in selected.distinct()) {
            val validImage = try {
                uri.scheme == "content" && isImage(uri) && takeGrant(uri)
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
            if (!validImage) {
                rejected++
            } else if (uri !in old) {
                accepted += uri
            }
        }
        if (accepted.isEmpty()) return@synchronized FeedImageAddResult(0, rejected, true)
        val saved = save(collection, old + accepted)
        FeedImageAddResult(if (saved) accepted.size else 0, rejected, saved)
    }

    fun remove(collection: FeedImageCollection, uri: Uri): Boolean = synchronized(preferences) {
        val old = load(collection)
        if (uri !in old) return@synchronized false
        if (!save(collection, old.filterNot { it == uri })) return@synchronized false
        if (FeedImageCollection.entries.filterNot { it == collection }.none { uri in load(it) }) releaseGrant(uri)
        true
    }

    fun load(collection: FeedImageCollection): List<Uri> {
        val raw = preferences.getString(collection.preferenceKey, null) ?: return emptyList()
        return try {
            val data = JSONArray(raw)
            buildList {
                for (index in 0 until data.length()) {
                    val value = data.optString(index)
                    if (value.startsWith("content://")) add(Uri.parse(value))
                }
            }.distinct()
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun save(collection: FeedImageCollection, items: List<Uri>): Boolean =
        preferences.edit().putString(collection.preferenceKey, JSONArray().apply { items.forEach { put(it.toString()) } }.toString()).commit()
}

internal class FeedImageCollectionCard(
    context: Context,
    private val collection: FeedImageCollection,
    private val selections: FeedImageSelections,
    private val onPick: (FeedImageCollection) -> Unit,
    private val onOpen: (Uri, String) -> Unit,
    private val onShare: (Uri, String) -> Unit,
    private val onRemove: (Uri) -> Unit,
    private val loadThumbnail: (Uri, Int, Int) -> Bitmap? = { uri, width, height -> loadFeedImageThumbnail(context, uri, width, height) },
) : LinearLayout(context) {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var executor: java.util.concurrent.ExecutorService? = null
    private val pending = mutableSetOf<java.util.concurrent.Future<*>>()
    private var generation = 0
    private var colors: FeedColors? = null

    init {
        orientation = VERTICAL
        setPadding(dp(14), dp(6), dp(14), dp(10))
        background = rounded(surface(), 16)
        refresh()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        refresh()
    }

    override fun onDetachedFromWindow() {
        generation++
        pending.forEach { it.cancel(true) }
        pending.clear()
        executor?.shutdownNow()
        executor = null
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refresh()
    }

    internal fun applyFeedColors(feedColors: FeedColors) {
        colors = feedColors
        (background as GradientDrawable).setColor(surface())
        refresh()
    }

    internal fun refresh() {
        generation++
        val current = generation
        pending.forEach { it.cancel(true) }
        pending.clear()
        removeAllViews()
        val title = TextView(context).apply {
            text = context.getString(collection.titleRes)
            textSize = 18f
            typeface = resources.getFont(R.font.inter_medium)
            setTextColor(textColor())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
        }
        ViewCompat.setAccessibilityHeading(title, true)
        val add = actionButton(context.getString(collection.addLabelRes), context.getString(collection.addLabelRes)) {
            onPick(collection)
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(add, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        })
        val items = selections.load(collection)
        if (items.isEmpty()) {
            addView(TextView(context).apply {
                text = context.getString(R.string.feed_images_empty, context.getString(collection.titleRes))
                textSize = 14f
                setTextColor(mutedColor())
                setPadding(0, dp(4), 0, dp(8))
            })
            return
        }
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
            isNestedScrollingEnabled = false
            adapter = object : RecyclerView.Adapter<ImageTile>() {
                override fun getItemCount() = items.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ImageTile(LinearLayout(parent.context))
                override fun onBindViewHolder(holder: ImageTile, position: Int) = holder.bind(items[position], position, current)
                override fun onViewRecycled(holder: ImageTile) = holder.clear()
            }
        }
        addView(recycler, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private inner class ImageTile(val tile: LinearLayout) : RecyclerView.ViewHolder(tile) {
        private lateinit var uri: Uri
        private lateinit var itemLabel: String
        private var worker: java.util.concurrent.Future<*>? = null
        private var binding = 0

        private val preview = FrameLayout(context)
        private val image = ImageView(context)
        private val unavailable = TextView(context)
        private val label = TextView(context)
        private val share = actionButton(context.getString(R.string.feed_image_share), "") { onShare(uri, itemLabel) }
        private val remove = iconButton("") { onRemove(uri) }

        init {
            tile.orientation = VERTICAL
            tile.setPaddingRelative(dp(4), dp(4), dp(8), dp(4))
            tile.layoutParams = RecyclerView.LayoutParams(dp(176), ViewGroup.LayoutParams.WRAP_CONTENT)
            preview.apply {
                background = rounded(colors?.pill(0xff31394d.toInt()) ?: 0xff31394d.toInt(), 12)
                clipToOutline = true
                isFocusable = true
                setOnClickListener { onOpen(uri, itemLabel) }
            }
            image.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            unavailable.apply {
                text = context.getString(R.string.feed_image_preview_unavailable)
                textSize = 14f
                setTextColor(textColor())
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            preview.addView(image, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(112)))
            preview.addView(unavailable, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(112)))
            tile.addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, dp(112)))
            label.apply {
                textSize = 14f
                setTextColor(textColor())
                typeface = resources.getFont(R.font.inter_medium)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(40)
            }
            tile.addView(label)
            tile.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(share, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(remove)
            })
        }

        fun bind(boundUri: Uri, position: Int, bindGeneration: Int) {
            clear()
            uri = boundUri
            itemLabel = context.getString(collection.itemLabelRes, position + 1)
            val description = context.getString(collection.openLabelRes, itemLabel)
            preview.contentDescription = description
            image.contentDescription = description
            label.text = itemLabel
            share.contentDescription = context.getString(R.string.feed_image_share_item, itemLabel)
            remove.contentDescription = context.getString(R.string.feed_image_remove_item, itemLabel)
            val token = binding
            worker = executor?.submit {
                val bitmap = loadFeedImageThumbnailSafely(boundUri, dp(176), dp(112), loadThumbnail)
                handler.post {
                    if (isAttachedToWindow && bindGeneration == generation && token == binding) {
                        if (bitmap == null) unavailable.visibility = View.VISIBLE else image.setImageBitmap(bitmap)
                        worker?.let { pending.remove(it) }
                        worker = null
                    } else bitmap?.recycle()
                }
            }
            worker?.let { pending += it }
        }

        fun clear() {
            binding++
            worker?.let { pending.remove(it); it.cancel(true) }
            worker = null
            image.setImageDrawable(null)
            unavailable.visibility = View.GONE
        }
    }

    private fun actionButton(label: String, description: String, click: () -> Unit) =
        TextView(context).apply {
            text = label
            contentDescription = description
            textSize = 13f
            setTextColor(actionColor())
            typeface = resources.getFont(R.font.inter_medium)
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            maxLines = 2
            isFocusable = true
            background = ripple()
            setOnClickListener { click() }
        }

    private fun iconButton(description: String, click: () -> Unit) = ImageButton(context, null, android.R.attr.borderlessButtonStyle).apply {
        setImageResource(R.drawable.ic_popup_remove)
        imageTintList = ColorStateList.valueOf(actionColor())
        contentDescription = description
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        background = ripple()
        setOnClickListener { click() }
    }

    private fun surface() = colors?.card ?: 0xff101f5b.toInt()
    private fun textColor() = colors?.text(Color.WHITE, surface()) ?: Color.WHITE
    private fun mutedColor() = colors?.text(0xffd0d0d0.toInt(), surface()) ?: 0xffd0d0d0.toInt()
    private fun actionColor() = colors?.accent(surface()) ?: Color.WHITE
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x338590ae), rounded(Color.TRANSPARENT, 12), null)
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}

internal fun loadFeedImageThumbnailSafely(uri: Uri, width: Int, height: Int, load: (Uri, Int, Int) -> Bitmap?): Bitmap? = try {
    load(uri, width, height)
} catch (_: SecurityException) {
    null
} catch (_: FileNotFoundException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: IOException) {
    null
}

private fun loadFeedImageThumbnail(context: Context, uri: Uri, width: Int, height: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        return context.contentResolver.loadThumbnail(uri, Size(width, height), CancellationSignal())
    }
    return decodeFeedImagePreview(width, height) { context.contentResolver.openInputStream(uri) }
}

internal fun decodeFeedImagePreview(width: Int, height: Int, open: () -> java.io.InputStream?): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val stream = open() ?: return null
    stream.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > width * 2 || bounds.outHeight / sample > height * 2) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return open()?.use { BitmapFactory.decodeStream(it, null, options) }
}
