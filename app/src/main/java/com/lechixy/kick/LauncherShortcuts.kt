package com.lechixy.kick

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.Icon
import androidx.core.content.ContextCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.lechixy.kick.data.account.model.AccountSession
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class LauncherDestination(val route: String, val label: Int, val glyph: Int) {
    Following("following", R.string.following, R.drawable.favorite_24dp_e3e3e3_fill0_wght400_grad0_opsz24),
    Search("search", R.string.search, R.drawable.search_24dp_e3e3e3_fill0_wght400_grad0_opsz24),
    You("you", R.string.you_title, R.drawable.person_24dp_e3e3e3_fill0_wght400_grad0_opsz24);

    companion object {
        private const val ACTION = "com.lechixy.kick.action.OPEN_LAUNCHER_SHORTCUT"
        private const val EXTRA_ROUTE = "launcher_shortcut_route"

        fun fromIntent(intent: Intent): LauncherDestination? =
            if (intent.action == ACTION) entries.firstOrNull { it.route == intent.getStringExtra(EXTRA_ROUTE) }
            else null
    }

    fun shortcut(context: Context, size: Int, avatar: Bitmap? = null): ShortcutInfo =
        ShortcutInfo.Builder(context, route)
            .setShortLabel(context.getString(label))
            .setRank(ordinal)
            .setIcon(createShortcutIcon(context, size, glyph, avatar))
            .setIntent(
                Intent(context, MainActivity::class.java)
                    .setAction(ACTION)
                    .putExtra(EXTRA_ROUTE, route)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            .build()
}

internal suspend fun publishLauncherShortcuts(context: Context, session: StateFlow<AccountSession>) {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return
    val iconSize = minOf(manager.iconMaxWidth, manager.iconMaxHeight).coerceAtLeast(1)
    val defaultShortcuts = LauncherDestination.entries.map { it.shortcut(context, iconSize) }
    session.map { state -> state.profile?.avatar?.takeIf { state.signedIn && it.isNotBlank() } }
        .distinctUntilChanged()
        .collectLatest { avatarUrl ->
            manager.setDynamicShortcuts(defaultShortcuts)
            if (avatarUrl != null) {
                val request = ImageRequest.Builder(context)
                    .data(avatarUrl)
                    .size(iconSize)
                    .allowHardware(false)
                    .build()
                val avatar = SingletonImageLoader.get(context).execute(request).image?.toBitmap()
                if (avatar != null) {
                    manager.updateShortcuts(listOf(LauncherDestination.You.shortcut(context, iconSize, avatar)))
                }
            }
        }
}

private fun createShortcutIcon(context: Context, size: Int, glyph: Int, avatar: Bitmap?): Icon {
    val icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(icon)
    // Keep the same visible glyph size when switching from an adaptive layer to a flat bitmap.
    val inset = size / 8
    val edge = size - inset
    if (avatar == null) {
        ContextCompat.getDrawable(context, glyph)?.apply {
            setBounds(inset, inset, edge, edge)
            draw(canvas)
        }
        val gradientPaint = Paint().apply {
            shader = LinearGradient(
                inset.toFloat(), inset.toFloat(), edge.toFloat(), edge.toFloat(),
                Color.rgb(0, 255, 255), Color.rgb(0, 100, 255), Shader.TileMode.CLAMP,
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), gradientPaint)
    } else {
        val diameter = (edge - inset).toFloat()
        val scale = diameter / minOf(avatar.width, avatar.height)
        val crop = Matrix().apply {
            setScale(scale, scale)
            postTranslate((size - avatar.width * scale) / 2, (size - avatar.height * scale) / 2)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(avatar, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(crop)
            }
        }
        canvas.drawCircle(size / 2f, size / 2f, diameter / 2, paint)
    }
    return Icon.createWithBitmap(icon)
}
