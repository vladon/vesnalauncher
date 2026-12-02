package dev.vladon.vesna.launcher.workspace

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout

/** A debug-only provider configuration screen with explicit success and cancel results. */
class WidgetFixtureConfigureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Button(context).apply {
                this.id = android.R.id.button1
                text = "Complete widget configuration"
                setOnClickListener {
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                    finish()
                }
            })
            addView(Button(context).apply {
                this.id = android.R.id.button2
                text = "Cancel widget configuration"
                setOnClickListener { finish() }
            })
        })
    }
}
