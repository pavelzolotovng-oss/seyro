package com.seyro.vpn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

enum class SeyroGlyph { HOME, SERVERS, SUBSCRIPTION, SETTINGS, POWER, NETWORK, ROUTING, PALETTE, CORE, UPDATE }

@Composable
fun SeyroIcon(glyph: SeyroGlyph, modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) {
 Canvas(modifier) {
  val u = minOf(size.width, size.height) / 24f
  val ox = (size.width - 24*u)/2
  val oy = (size.height - 24*u)/2
  fun pt(x: Float, y: Float) = Offset(ox+x*u, oy+y*u)
  val stroke = Stroke(1.8f*u, cap = StrokeCap.Round, join = StrokeJoin.Round)
  fun line(vararg xy: Float) {
   val p = Path()
   p.moveTo(pt(xy[0],xy[1]).x,pt(xy[0],xy[1]).y)
   for (i in 2 until xy.size step 2) p.lineTo(pt(xy[i],xy[i+1]).x,pt(xy[i],xy[i+1]).y)
   drawPath(p,tint,style=stroke)
  }
  fun circle(x: Float,y: Float,r: Float) = drawCircle(tint,r*u,pt(x,y),style=stroke)
  fun rect(x: Float,y: Float,w: Float,h: Float) = line(x,y,x+w,y,x+w,y+h,x,y+h,x,y)
  when(glyph) {
   SeyroGlyph.HOME -> { line(3f,11f,12f,3f,21f,11f); line(5f,10f,5f,21f,10f,21f,10f,15f,14f,15f,14f,21f,19f,21f,19f,10f) }
   SeyroGlyph.SERVERS -> { rect(3f,4f,18f,7f); rect(3f,13f,18f,7f); circle(6f,7.5f,.6f); circle(6f,16.5f,.6f); line(10f,7.5f,18f,7.5f); line(10f,16.5f,18f,16.5f) }
   SeyroGlyph.SUBSCRIPTION -> { rect(3f,5f,18f,14f); line(3f,10f,21f,10f); line(6f,15f,11f,15f) }
   SeyroGlyph.SETTINGS -> { circle(12f,12f,7f); circle(12f,12f,3f); for(i in 0..7) { val a=i*Math.PI/4; val x=kotlin.math.cos(a).toFloat(); val y=kotlin.math.sin(a).toFloat(); line(12+7*x,12+7*y,12+10*x,12+10*y) } }
   SeyroGlyph.POWER -> { line(12f,2f,12f,12f); drawArc(tint,-45f,270f,false,pt(3f,3f),androidx.compose.ui.geometry.Size(18*u,18*u),style=stroke) }
   SeyroGlyph.NETWORK -> { circle(12f,12f,9f); line(3f,12f,21f,12f); drawOval(tint,pt(8f,3f),androidx.compose.ui.geometry.Size(8*u,18*u),style=stroke) }
   SeyroGlyph.ROUTING -> { circle(5f,5f,2f); circle(19f,5f,2f); circle(12f,19f,2f); line(5f,7f,5f,12f,19f,12f,19f,7f); line(12f,12f,12f,17f) }
   SeyroGlyph.PALETTE -> { circle(12f,12f,9f); circle(8f,8f,1f); circle(15f,7f,1f); circle(17f,13f,1f); circle(9f,16f,1f) }
   SeyroGlyph.CORE -> { rect(6f,6f,12f,12f); rect(9f,9f,6f,6f); for(i in listOf(8f,12f,16f)) { line(i,3f,i,6f); line(i,18f,i,21f); line(3f,i,6f,i); line(18f,i,21f,i) } }
   SeyroGlyph.UPDATE -> { drawArc(tint,-80f,290f,false,pt(3f,3f),androidx.compose.ui.geometry.Size(18*u,18*u),style=stroke); line(21f,3f,21f,9f,15f,9f) }
  }
 }
}
