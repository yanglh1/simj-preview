package com.sansim.app

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerStrategy
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.*
import kotlin.math.ceil

// Only the page goes into this layer. The controls are siblings, never their own input.
internal class Backdrop(val page: GraphicsLayer) : NestedScrollConnection {
    val lenses = mutableStateMapOf<Any, Lens>()
    var homeList by mutableStateOf<androidx.compose.foundation.lazy.LazyListState?>(null)
    var origin by mutableStateOf(Offset.Zero)
    var frame by mutableIntStateOf(0)
        private set

    // LazyColumn may move its own layer without invalidating sibling render nodes.
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed != Offset.Zero) frame++
        return Offset.Zero
    }
}
internal val LocalPageCapture = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalBarSpace = compositionLocalOf { 78.dp }
internal val LocalHeadSpace = compositionLocalOf { 0.dp }

@Composable internal fun rememberBackdrop(): Backdrop {
    val page = rememberGraphicsLayer()
    return remember(page) { Backdrop(page) }
}

@Composable internal fun Modifier.capturePage(source: Backdrop): Modifier {
    val native = Build.VERSION.SDK_INT >= 32
    val crop = rememberGraphicsLayer()
    val across = if (!native) rememberGraphicsLayer() else null
    val down = if (!native) rememberGraphicsLayer() else null
    return nestedScroll(source).onGloballyPositioned {
        source.origin = it.positionInRoot()
    }.drawWithCache {
        val factor = if (native) 2f else 4.dp.toPx().coerceAtLeast(2f)
        val tile = IntSize(ceil(size.width/factor).toInt(),ceil(size.height/factor).toInt())
        val radius = 10.dp.toPx()/factor
        crop.clip = true
        if (native) crop.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        val mask = Path()
        source.lenses.values.forEach { lens ->
            val bounds = lens.bounds.translate(-source.origin)
            val arc = androidx.compose.ui.geometry.CornerRadius(lens.radius)
            mask.addRoundRect(androidx.compose.ui.geometry.RoundRect(bounds, arc))
        }
        onDrawWithContent {
            source.frame
            source.homeList?.let { it.layoutInfo }
            source.page.record { this@onDrawWithContent.drawContent() }
            drawLayer(source.page)
            if (!mask.isEmpty) {
                crop.record(tile) {
                    scale(1f/factor,1f/factor,Offset.Zero) { drawLayer(source.page) }
                }
                val filtered = if (across != null && down != null) {
                    across.compositingStrategy = LayerStrategy.Offscreen
                    down.compositingStrategy = LayerStrategy.Offscreen
                    across.record(tile) { softPass(crop,true) }
                    down.record(tile) { softPass(across,false) }
                    down
                } else crop
                clipPath(mask) {
                    scale(factor,factor,Offset.Zero) { drawLayer(filtered) }
                }
            }
        }
    }
}

internal data class Lens(val bounds: Rect, val radius: Float)

@Composable private fun Modifier.glassBounds(shape: Shape): Modifier {
    val source = LocalBackdrop.current ?: return this
    val id = remember { Any() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    DisposableEffect(source,id) { onDispose { source.lenses.remove(id) } }
    return onGloballyPositioned {
        val size = it.size.toSize()
        val bounds = Rect(it.positionInRoot(),size)
        val radius = (shape as? RoundedCornerShape)?.topStart?.toPx(size,density) ?: 0f
        source.lenses[id] = Lens(bounds, radius.coerceAtMost(size.minDimension/2f))
    }
}

// API 31 can reuse a RenderNode without updating its recorded blur. Use software
// sampling on API 31 as well as older devices; native blur is enabled from API 32. Each new
// tap has weight 1/n so the previous n-1 samples retain equal weights.
private fun DrawScope.softPass(input: GraphicsLayer, horizontal: Boolean) {
    val paint = Paint()
    val canvas = drawContext.canvas
    val bounds = Rect(Offset.Zero, size)
    for (i in -3..3) {
        val d = i.toFloat()
        paint.alpha = 1f / (i + 4)
        canvas.saveLayer(bounds, paint)
        translate(if (horizontal) d else 0f, if (horizontal) 0f else d) { drawLayer(input) }
        canvas.restore()
    }
}

@Composable internal fun Modifier.frostedSurface(shape: Shape = RoundedCornerShape(50)): Modifier {
    val dark = LocalIsDark.current
    val milk = if (dark) Color(0xff202838) else Color(0xfff8fbff)
    val rim = Brush.verticalGradient(listOf(Color.White.copy(if(dark) .40f else .98f),
        Color.White.copy(if(dark) .09f else .52f),Color(0xff8b9dbb).copy(.29f)))
    val wash = Brush.verticalGradient(listOf(milk.copy(.64f),milk.copy(.38f),milk.copy(.53f)))
    return shadow(6.dp,shape,clip=false,ambientColor=Color(0xff526483),spotColor=Color(0xff465572))
        .clip(shape).glassBounds(shape).background(wash).border(1.dp,rim,shape)
}

// A soft local reflection keeps the surface visible on an empty white page.
@Composable internal fun Modifier.edgeLight(home: Boolean): Modifier {
    val dark = LocalIsDark.current
    return drawWithCache {
        fun light(x: Float, y: Float, color: Color) = Brush.radialGradient(
            listOf(color.copy(if (dark) .36f else .235f),color.copy(0f)),
            Offset(size.width*x,y), 158.dp.toPx())
        val left = light(.17f,size.height,Color(0xff4aaaff))
        val right = light(.85f,size.height,Color(0xff9281ff))
        val sky = light(.84f,0f,Color(0xff74aeff))
        val ice = light(.08f,0f,Color(0xff42c7d6))
        onDrawWithContent {
            drawContent()
            drawRect(left); drawRect(right)
            if (home) { drawRect(sky); drawRect(ice) }
        }
    }
}