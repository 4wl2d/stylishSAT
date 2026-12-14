package com.tomilov.stylishsat.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.tomilov.stylishsat.curriculum.District
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion

/** Original cut-paper landscapes. The small arrival animation finishes, even on an idle screen. */
@Composable
fun PortPostcard(district: District, modifier: Modifier = Modifier, animate: Boolean = true) {
    val still = LocalReducedMotion.current || !animate
    val arrival = remember(district, still) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(arrival) {
        if (!still) arrival.animateTo(1f, tween(780, easing = FastOutSlowInEasing))
    }
    Canvas(modifier.clipToBounds()) {
        val u = maxOf(size.width / 360f, size.height / 140f)
        translate((size.width - u * 360) / 2, (size.height - u * 140) / 2) {
            scale(u, u, Offset.Zero) {
                Postcard(this).paint(district, arrival.value)
            }
        }
    }
}

private class Postcard(private val canvas: DrawScope) {
    private val night = Color(0xff14282e)
    private val green = Color(0xff226b64)
    private val mist = Color(0xff79c8bf)
    private val paper = Color(0xfffff2d3)
    private val gold = Color(0xffffce54)
    private val red = Color(0xfff26142)
    private val lime = Color(0xffd5f53e)
    private val lilac = Color(0xffb6a0e8)

    private fun box(c: Color, x: Int, y: Int, w: Int, h: Int, r: Int = 0) {
        canvas.drawRoundRect(c, Offset(x.toFloat(), y.toFloat()), Size(w.toFloat(), h.toFloat()), CornerRadius(r.toFloat()))
    }
    private fun disc(c: Color, x: Int, y: Int, r: Int) =
        canvas.drawCircle(c, r.toFloat(), Offset(x.toFloat(), y.toFloat()))
    private fun line(c: Color, x: Int, y: Int, xx: Int, yy: Int, w: Float = 2f) =
        canvas.drawLine(c, Offset(x.toFloat(), y.toFloat()), Offset(xx.toFloat(), yy.toFloat()), w, StrokeCap.Round)
    private fun cut(c: Color, vararg xy: Int) = canvas.drawPath(Path().apply {
        moveTo(xy[0].toFloat(), xy[1].toFloat())
        for (i in 2 until xy.size step 2) lineTo(xy[i].toFloat(), xy[i+1].toFloat())
        close()
    }, c)

    fun paint(district: District, t: Float) {
        val sky = when (district) {
            District.HARBOUR -> Color(0xff9dd8d0)
            District.MARKET -> Color(0xffffd079)
            District.STREETS -> Color(0xffe5cafa)
            District.STUDIO -> Color(0xfff59b78)
            District.RADIO -> Color(0xff6359a2)
            District.SQUARE -> Color(0xffb7d8fa)
        }
        box(sky, 0, 0, 360, 140)
        val sun = if (district == District.RADIO) paper else if (district == District.STUDIO) gold else red
        disc(sun, 246, 52 + ((1 - t) * 26).toInt(), 35)
        for ((x, y) in listOf(45 to 22, 145 to 44, 306 to 35)) {
            val drift = (x + (1 - t) * 14).toInt()
            box(paper, drift, y, 34, 5, 3)
            box(paper, drift + 10, y - 4, 14, 5, 3)
        }
        cut(green, -20,95, 30,68, 80,83, 120,57, 176,76, 210,64, 272,79, 320,53, 378,87, 380,147, -20,147)
        for (i in 0..12) {
            val x = i * 31 - 10
            val y = 74 + (i * 13 % 18)
            val wall = listOf(paper, mist, gold, red)[i % 4]
            box(wall, x, y, 29, 28)
            cut(night, x-2,y, x+13,y-11, x+31,y)
            repeat(3) { box(green, x+4+it*8, y+4, 4, 7) }
        }
        box(night, 0, 96, 360, 44)
        for (index in 0..2) {
            val x = 165 + index*16 + (24*t).toInt()
            val y = listOf(22, 13, 25)[index]
            line(night, x-5,y-3, x,y)
            line(night, x,y, x+4,y-4)
        }
        when (district) {
            District.HARBOUR -> harbour(t)
            District.MARKET -> market()
            District.STREETS -> tram(t)
            District.STUDIO -> studio()
            District.RADIO -> radio(t)
            District.SQUARE -> square()
        }
    }

    private fun harbour(t: Float) {
        box(green, 0, 100, 360, 40)
        for (i in 0..28) {
            val x = (i * 47) % 375 - 12
            val y = 104 + (i * 13) % 35
            line(if (i % 4 == 0) paper else mist, x, y, x+7+i%13, y, 1.6f)
        }
        cut(night, -10,89, 20,72, 77,85, 132,98, 103,111, -10,111)
        // Lighthouse, viewing deck and alternating bands.
        cut(paper, 37,95, 48,34, 66,34, 77,95)
        cut(red, 44,57, 46,45, 68,45, 70,57)
        cut(red, 39,82, 42,68, 72,68, 75,82)
        box(night, 44, 32, 26, 5)
        box(night, 48, 17, 18, 15)
        box(lime, 52, 21, 10, 10)
        cut(red, 43,18, 57,8, 71,18)
        box(night, 53,84,8,12,4)
        box(night, 62,101,46,5,2)
        val shift = ((1-t)*18).toInt()
        canvas.translate(shift.toFloat(), 0f) {
            cut(night, 171,107, 269,107, 248,123, 188,123)
            line(paper, 190,118, 247,118)
            box(night, 222, 34, 3, 75)
            cut(paper, 218,42, 218,102, 176,102)
            cut(lime, 229,54, 260,102, 229,102)
            cut(red, 225,34, 245,39, 225,44)
        }
        cut(night, 282,140, 312,113, 334,102, 371,96, 370,140)
        for (x in listOf(15, 95, 320, 341)) {
            box(night, x, 92, 7, 35, 3)
            box(paper, x, 98, 7, 4)
        }
    }

    private fun market() {
        box(green, 0, 106, 360, 34)
        box(night, 65, 43, 227, 91)
        box(paper, 73, 46, 211, 50)
        box(night, 94, 15, 165, 12, 4)
        repeat(10) { i ->
            val color = if (i % 2 == 0) red else paper
            val x = 53 + 25*i
            cut(color, 76+i*20,23, 96+i*20,23, x+25,49, x,49)
            disc(color, x+12,49,12)
        }
        for (i in 0..2) {
            val start = 83+i*69
            val fruit = listOf(red, gold, green)[i]
            for (j in 0..2) {
                disc(night,start+19*j,87,11)
                disc(fruit,start+19*j,86,9)
            }
            disc(fruit,start+19,71,10)
            cut(green,start+20,64, start+22,56, start+32,55)
            box(gold, start-7, 101, 57, 24)
            line(night,start,108,start+41,108)
            line(night,start,117,start+41,117)
        }
        for (x in listOf(24, 332)) tree(x, 88)
    }

    private fun tram(t: Float) {
        box(mist, 0, 106, 360, 34)
        line(night,0,122,360,122,4f)
        line(night,0,19,360,19)
        canvas.translate(-32*(1-t), 0f) {
            line(night,128,44,155,19,4f)
            line(night,155,19,180,44,4f)
            box(night,61,39,238,73,12)
            box(red,65,45,230,62,8)
            repeat(7) { i ->
                val x = 75+i*31
                box(night,x,51,25,29,3)
                box(paper,x+2,53,21,24,2)
                line(mist,x+4,66,x+11,56)
                line(mist,x+5,73,x+16,57)
            }
            box(gold,65,86,230,5)
            for (x in listOf(90, 120, 240, 270)) {
                disc(night,x,111,10)
                disc(paper,x,111,4)
            }
            disc(lime,281,98,5)
            box(night,153,49,52,59,3)
            for (x in listOf(157,181)) box(mist,x,54,20,31,3)
            box(mist,178,52,2,54)
        }
        tree(328,76)
    }

    private fun tree(x: Int, y: Int) {
        box(night, x-3,y,6,35)
        disc(night,x,y-10,20)
        disc(green,x-3,y-16,18)
        disc(lime,x-8,y-20,7)
        line(night,x,y+14,x+9,y-14,3f)
    }

    private fun studio() {
        box(night, 54, 15, 250, 128, 12)
        box(paper, 62, 23, 234, 110)
        // Three colour plates, hung on a string in the print shop.
        line(green,62,32,296,32)
        repeat(3) { n ->
            val x = 75+n*74
            box(listOf(mist, gold, lilac)[n],x,38,62,76)
            box(red,x+27,28,8,16,2)
            if (n == 0) {
                disc(paper,x+29,72,21)
                cut(red,x,114, x+24,71, x+62,114)
                cut(green,x+16,114, x+43,83, x+62,114)
            } else if (n == 1) {
                for (j in 0..3) disc(listOf(night, red, paper, night)[j],x+31,78,25-6*j)
            } else {
                repeat(3) { j -> box(if (j == 1) red else night,x+8+j*17,53+j*5,13,49-j*5,7) }
            }
        }
        box(green,0,126,360,14)
        line(gold,15,135,93,135,4f)
        line(gold,266,135,340,135,4f)
    }

    private fun radio(t: Float) {
        for (i in 0..16) disc(paper, (13+i*97)%343, 7+(i*23)%48, 1)
        box(night, 67, 31, 226, 97, 15)
        box(lilac, 73, 37, 214, 85, 12)
        box(night, 97, 18, 166, 16, 8)
        box(lilac, 104, 24, 152, 7, 4)
        disc(night, 119, 80, 34)
        disc(paper, 119, 80, 27)
        disc(night, 119, 80, 23)
        disc(red, 119, 80, 10)
        box(night, 167, 49, 108, 32, 5)
        repeat(19) { i ->
            val h = (3 + ((i * 17) % 10) * t).toInt()
            line(lime,176+i*5,65-h,176+i*5,65+h,3f)
        }
        for (x in listOf(181, 216, 251)) {
            disc(night,x,101,13)
            disc(gold,x,101,9)
            line(night,x,101,x+5,95)
        }
    }

    private fun square() {
        box(mist,0,105,360,35)
        for (x in listOf(36, 82, 291, 336)) tree(x,81)
        box(night,110, 112, 144, 15, 8)
        box(paper,121, 105, 122, 12, 6)
        box(night,172, 62, 20, 44)
        cut(paper,145,63,219,63,193,83,171,83)
        line(night,145,62,219,62,6f)
        for (x in listOf(125,239)) {
            val dx = if (x<182) 1 else -1
            for (i in 0..13) {
                val y = (26+(i-9)*(i-9)*0.92).toInt()
                disc(paper, x+i*4*dx,y,3)
            }
        }
        line(paper,182,55,182,20,4f)
        disc(gold,182,14,7)
        box(night,15,132,97,3,1)
        box(night,260,132,122,3,1)
    }
}
