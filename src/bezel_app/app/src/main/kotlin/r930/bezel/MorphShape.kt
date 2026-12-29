// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.bezel

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath

private const val WAVES = 12

/** From a circle (0) to Material 3 Expressive's twelve-sided cookie (1); both have radius 1. */
private val circleToCookie =
    Morph(
        RoundedPolygon.circle(WAVES),
        RoundedPolygon.star(WAVES, innerRadius = 0.8f, rounding = CornerRounding(0.5f))
    )

/** A spring may overshoot [progress] a little: the waves then swing, which is wanted. */
class MorphShape(private val progress: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val path = Path()
        path.addPath(circleToCookie.toPath(progress).asComposePath())
        val matrix = Matrix()
        matrix.translate(size.width / 2, size.height / 2)
        matrix.scale(size.width / 2, size.height / 2)
        // turns by one wave on the way
        matrix.rotateZ(progress * 360f / WAVES)
        path.transform(matrix)
        return Outline.Generic(path)
    }
}
