/*
 * Skald — generated cover art for books that ship without a cover image.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.cover

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.skald.ui.theme.FigtreeFamily
import com.skald.ui.theme.LiterataFamily
import kotlin.math.absoluteValue
import kotlin.math.min

/** One of eight generated covers; picked from the title so a book always gets the same one. */
enum class CoverArt(
    val stops: List<Pair<Float, Color>>,
    val ink: Color,
    val motif: Color,
) {
    EMBER(listOf(0f to Color(0xFF3A0D06), 0.55f to Color(0xFF8F2A12), 1f to Color(0xFFE0783A)), Color(0xFFFFF1E0), Color(0xFFFFCF8A)),
    TIDE(listOf(0f to Color(0xFF06233A), 0.6f to Color(0xFF0D5A73), 1f to Color(0xFF5FB8B0)), Color(0xFFE9FBFF), Color(0x2EE9FBFF)),
    MOSS(listOf(0f to Color(0xFF1C2A12), 0.6f to Color(0xFF3F5A1F), 1f to Color(0xFFA7B85A)), Color(0xFFF4F7DF), Color(0x730A1005)),
    DUSK(listOf(0f to Color(0xFF2A0F24), 0.55f to Color(0xFF6D2245), 1f to Color(0xFFE08A6E)), Color(0xFFFFEEE6), Color(0xFFFFE0CF)),
    INK(listOf(0f to Color(0xFF141210), 1f to Color(0xFF2B2620)), Color(0xFFE8C877), Color(0xFFC9A24A)),
    SAND(listOf(0f to Color(0xFFF1DFC0), 0.7f to Color(0xFFD6A86A), 1f to Color(0xFF8A5A2B)), Color(0xFF2B1A0E), Color(0xFF2B1A0E)),
    FROST(listOf(0f to Color(0xFFE4EEF2), 0.55f to Color(0xFFA9C3CF), 1f to Color(0xFF3D5A6B)), Color(0xFF12222B), Color(0xFF2A4352)),
    ROSE(listOf(0f to Color(0xFF3B0A16), 1f to Color(0xFFA3243F)), Color(0xFFFFE3E8), Color(0x38FFC8D2));

    companion object {
        fun forTitle(title: String): CoverArt = entries[title.hashCode().absoluteValue % entries.size]
    }
}

/**
 * Cover for a book without an image. Wide enough covers (≥ 96 dp) carry the
 * title in a top band and the author in a bottom band; the motif is drawn
 * only inside the middle band, so text and art can never overlap. Smaller
 * covers are art-only and the caller puts the title beside or under them.
 */
@Composable
fun GeneratedCover(
    title: String,
    author: String?,
    modifier: Modifier = Modifier,
    art: CoverArt = CoverArt.forTitle(title),
) {
    BoxWithConstraints(
        modifier = modifier
            .background(Brush.verticalGradient(*art.stops.toTypedArray()))
            .drawWithContent {
                drawContent()
                drawSpine()
            }
    ) {
        if (maxWidth < 96.dp) {
            Motif(art, Modifier.fillMaxSize())
        } else {
            val large = maxWidth >= 132.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (large) 12.dp else 10.dp, vertical = if (large) 14.dp else 11.dp)
                    .clearAndSetSemantics { }
            ) {
                Text(
                    text = title,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        fontFamily = if (art == CoverArt.INK) FigtreeFamily else LiterataFamily,
                        fontWeight = if (art == CoverArt.INK) FontWeight.ExtraBold else FontWeight.Bold,
                        fontSize = if (large) 17.sp else 13.sp,
                        lineHeight = 1.08.em,
                        lineBreak = LineBreak.Heading,
                        color = art.ink,
                    )
                )
                Motif(art, Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp))
                if (!author.isNullOrBlank()) {
                    Text(
                        text = author.uppercase(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            fontFamily = FigtreeFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (large) 9.5.sp else 8.5.sp,
                            letterSpacing = 0.08.em,
                            lineHeight = 1.2.em,
                            color = art.ink.copy(alpha = 0.85f),
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun Motif(art: CoverArt, modifier: Modifier) {
    Box(modifier.clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) { drawMotif(art) }
    }
}

private fun DrawScope.drawSpine() {
    drawRect(
        Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = 0.28f),
            0.04f to Color.White.copy(alpha = 0.06f),
            0.09f to Color.Transparent,
        )
    )
}

private fun DrawScope.drawMotif(art: CoverArt) {
    val unit = min(size.width, size.height)
    val c = center
    when (art) {
        CoverArt.EMBER -> {
            val sun = Offset(size.width * 0.66f, c.y)
            drawCircle(art.motif.copy(alpha = 0.35f), radius = unit * 0.3f, center = sun)
            drawCircle(art.motif, radius = unit * 0.2f, center = sun)
        }

        CoverArt.TIDE -> {
            val origin = Offset(c.x, size.height * 1.1f)
            var r = unit * 0.25f
            while (r < size.height * 1.2f) {
                drawCircle(art.motif, radius = r, center = origin, style = Stroke(width = 2.dp.toPx()))
                r += 11.dp.toPx()
            }
        }

        CoverArt.MOSS -> {
            val step = 13.dp.toPx()
            var x = step / 2
            while (x < size.width) {
                drawRect(art.motif, topLeft = Offset(x, size.height * 0.2f), size = Size(3.dp.toPx(), size.height * 0.8f))
                x += step
            }
        }

        CoverArt.DUSK -> drawCircle(
            art.motif, radius = unit * 0.24f, center = Offset(size.width * 0.38f, c.y),
            style = Stroke(width = unit * 0.1f)
        )

        CoverArt.INK -> {
            drawCircle(art.motif, radius = unit * 0.3f, center = c, style = Stroke(width = 1.5.dp.toPx()))
            drawCircle(art.motif.copy(alpha = 0.4f), radius = unit * 0.37f, center = c, style = Stroke(width = 1.dp.toPx()))
        }

        CoverArt.SAND -> drawLine(
            art.motif, start = Offset(size.width * 0.2f, size.height), end = Offset(size.width * 0.8f, 0f),
            strokeWidth = 3.dp.toPx()
        )

        CoverArt.FROST -> drawPath(
            Path().apply {
                moveTo(0f, size.height)
                lineTo(size.width * 0.32f, size.height * 0.25f)
                lineTo(size.width * 0.5f, size.height * 0.55f)
                lineTo(size.width * 0.7f, size.height * 0.15f)
                lineTo(size.width, size.height)
                close()
            },
            art.motif
        )

        CoverArt.ROSE -> {
            val origin = Offset(size.width * 0.7f, size.height * 0.75f)
            var r = 4.dp.toPx()
            while (r < unit) {
                drawCircle(art.motif, radius = r, center = origin, style = Stroke(width = 2.dp.toPx()))
                r += 12.dp.toPx()
            }
        }
    }
}
