package eu.kanade.tachiyomi.util.system

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes

fun Context.toast(@StringRes resource: Int, duration: Int = Toast.LENGTH_SHORT): Toast =
    Toast.makeText(applicationContext, resource, duration).also { it.show() }
