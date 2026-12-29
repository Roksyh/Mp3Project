package dev.losku.volna

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
fun rememberMotion(): Pair<Animatable<Float, AnimationVector1D>, () -> Unit> {
    val progress=remember { Animatable(1f) }
    val scope=rememberCoroutineScope()
    val animate=LocalAnimate.current
    LaunchedEffect(animate) { if(!animate) progress.snapTo(1f) }
    return progress to {
        if(animate) scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f,tween(480,easing=FastOutSlowInEasing))
        }
        Unit
    }
}

@Composable
fun ShuffleButton(vm: PlayerModel) {
    val (progress,run)=rememberMotion()
    val enabled=vm.shuffle
    val color=if(enabled) accent else muted
    IconToggleButton(checked=enabled,onCheckedChange={ value ->
        vm.player?.shuffleModeEnabled=value
        run()
    },modifier=Modifier.semantics { contentDescription="Вперемешку" }) {
        Canvas(Modifier.size(25.dp)) {
            val scale=size.width/24f
            val t=progress.value
            withTransform({ scale(scale,scale,Offset.Zero) }) {
                // Both arrowheads follow the tangent of their own S curve.
                fun arrow(direction: Float, end: Float, tint: Color) {
                    fun point(u: Float): Offset {
                        val v=((u-.12f)/.76f).coerceIn(0f,1f)
                        return Offset(3f+17f*u,12f+direction*5.8f*cos(PI.toFloat()*v))
                    }
                    val line=Path()
                    for(i in 0..40) {
                        val p=point(end*i/40f)
                        if(i==0) line.moveTo(p.x,p.y) else line.lineTo(p.x,p.y)
                    }
                    drawPath(line,tint,style=Stroke(2.1f,cap=StrokeCap.Round))
                    val tip=point(end)
                    val d=tip-point(end-.02f)
                    val unit=d/d.getDistance()
                    for(side in listOf(-1f,1f)) {
                        val wing=tip-unit*3.1f+Offset(-unit.y,unit.x)*(3.1f*side)
                        drawLine(tint,tip,wing,2.1f,StrokeCap.Round)
                    }
                }
                for(dir in listOf(-1f,1f)) {
                    val u=if(dir>0) ((t-.12f)/.88f).coerceIn(0f,1f) else (t/.88f).coerceIn(0f,1f)
                    if(u<1f) arrow(dir,1f,color.copy(alpha=.20f))
                    arrow(dir,.08f+.92f*u,color)
                }
            }
        }
    }
}

@Composable
fun RepeatButton(vm: PlayerModel) {
    val (progress,run)=rememberMotion()
    val mode=vm.repeatMode
    IconButton(onClick={
        vm.player?.repeatMode=when(mode) { 0->2;2->1;else->0 }
        run()
    }, modifier=Modifier.semantics {
        stateDescription=when(mode) { 0->"Выключен";1->"Один трек";else->"Все треки" }
    }) {
        Icon(if(mode==1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,"Повтор",
            Modifier.graphicsLayer {
                rotationZ=(progress.value-1f)*180f
                val s=1f-.22f*sin(progress.value*PI.toFloat())
                scaleX=s; scaleY=s
            },tint=if(mode==0) muted else accent)
    }
}

@Composable
fun SkipButton(forward: Boolean, small: Boolean=false, skip: ()->Unit) {
    val (progress,run)=rememberMotion()
    IconButton(onClick={skip();run()}) {
        androidx.compose.foundation.layout.Box(Modifier.clipToBounds()) {
            Icon(if(forward) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious,
                if(forward) "Следующий" else "Предыдущий",
                Modifier.size(if(small) 24.dp else 36.dp).graphicsLayer {
                    val t=progress.value
                    translationX=(if(forward) 1 else -1)*size.width*(if(t<.5f) 2*t else 2*t-2)
                },tint=foreground)
        }
    }
}

@Composable
fun PlayGlyph(playing: Boolean, modifier: Modifier) {
    val glyphColor = ink
    val mix by animateFloatAsState(if(playing) 1f else 0f,
        if(LocalAnimate.current) tween(270) else snap(),label="Символ воспроизведения")
    Canvas(modifier.semantics { contentDescription=if(playing) "Пауза" else "Воспроизвести" }) {
        // Two adjoining trapezoids form a triangle and separate into pause bars.
        fun blend(a:Float,b:Float)=a+(b-a)*mix
        fun piece(left: Float,right: Float,lh: Float,rh: Float) {
            val path=Path()
            path.moveTo(left*size.width,(.5f-lh)*size.height)
            path.lineTo(right*size.width,(.5f-rh)*size.height)
            path.lineTo(right*size.width,(.5f+rh)*size.height)
            path.lineTo(left*size.width,(.5f+lh)*size.height)
            path.close()
            drawPath(path,glyphColor)
            drawPath(path,glyphColor,style=Stroke(size.width*.055f,join=StrokeJoin.Round))
        }
        piece(blend(.30f,.24f),blend(.56f,.40f),.30f,blend(.15f,.30f))
        piece(blend(.56f,.60f),blend(.82f,.76f),blend(.15f,.30f),blend(0f,.30f))
    }
}
