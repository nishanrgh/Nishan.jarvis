package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.HologramPart
import com.example.data.model.HologramShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class Vec3(val x: Float, val y: Float, val z: Float)

private data class ProjectedTriangle(
    val p1: Offset,
    val p2: Offset,
    val p3: Offset,
    val avgDepth: Float,
    val fillColor: Color,
    val strokeColor: Color,
    val strokeWidth: Float
)

private data class ProjectedBounds(
    val center: Offset,
    val radiusPx: Float
)

@Composable
fun Hologram3DCanvas(
    parts: List<HologramPart>,
    selectedPartId: String?,
    explodeFactor: Float,
    autoRotate: Boolean,
    onPartTapped: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var yawDeg by remember { mutableFloatStateOf(32f) }
    var pitchDeg by remember { mutableFloatStateOf(-18f) }
    var zoom by remember { mutableFloatStateOf(1f) }

    val partScreenBounds = remember { mutableStateMapOf<String, ProjectedBounds>() }

    val infiniteTransition = rememberInfiniteTransition(label = "hologram_anim")
    val spinOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_spin"
    )
    val scanlineProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scanline"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val effectiveYaw = if (autoRotate) yawDeg + spinOffset else yawDeg

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    yawDeg += pan.x * 0.45f
                    pitchDeg = (pitchDeg + pan.y * 0.45f).coerceIn(-80f, 80f)
                    zoom = (zoom * gestureZoom).coerceIn(0.55f, 2.2f)
                }
            }
            .pointerInput(parts) {
                detectTapGestures { tapOffset ->
                    val hit = partScreenBounds.entries
                        .mapNotNull { (id, bounds) ->
                            val dist = hypot(tapOffset.x - bounds.center.x, tapOffset.y - bounds.center.y)
                            if (dist <= bounds.radiusPx.coerceAtLeast(36f)) id to dist else null
                        }
                        .minByOrNull { it.second }
                    if (hit != null) {
                        onPartTapped(hit.first)
                    }
                }
            }
    ) {
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val minDim = size.width.coerceAtMost(size.height)
        val scalePx = minDim * 0.24f * zoom

        // Draw holographic projection emitter base rings
        drawHologramPedestal(centerX, size.height * 0.84f, minDim * 0.38f * zoom.coerceAtMost(1.2f), scanlineProgress)

        val yawRad = (effectiveYaw * PI / 180.0).toFloat()
        val pitchRad = (pitchDeg * PI / 180.0).toFloat()

        val allTriangles = mutableListOf<ProjectedTriangle>()
        partScreenBounds.clear()

        parts.forEach { part ->
            val isSelected = part.id == selectedPartId
            val baseColor = parseSafeColor(part.colorHex, Color(0xFF00E5FF))
            val accentColor = if (isSelected) Color(0xFFFFB020) else baseColor

            val meshTriangles = buildMeshForShape(part.shape)
            val partProjectedCenters = mutableListOf<Offset>()

            // Exploded offset pushes each part radially away from origin
            val radialLen = hypot(hypot(part.px, part.py), part.pz).coerceAtLeast(0.01f)
            val explodeScale = explodeFactor * 0.85f
            val ex = part.px + (part.px / radialLen) * explodeScale
            val ey = part.py + (part.py / radialLen) * explodeScale
            val ez = part.pz + (part.pz / radialLen) * explodeScale

            val prx = (part.rx * PI / 180.0).toFloat()
            val pry = (part.ry * PI / 180.0).toFloat()
            val prz = (part.rz * PI / 180.0).toFloat()

            meshTriangles.forEach { tri ->
                val v1 = transformPoint(tri.first, part.sx, part.sy, part.sz, prx, pry, prz, ex, ey, ez, yawRad, pitchRad)
                val v2 = transformPoint(tri.second, part.sx, part.sy, part.sz, prx, pry, prz, ex, ey, ez, yawRad, pitchRad)
                val v3 = transformPoint(tri.third, part.sx, part.sy, part.sz, prx, pry, prz, ex, ey, ez, yawRad, pitchRad)

                val p1 = project(v1, centerX, centerY, scalePx)
                val p2 = project(v2, centerX, centerY, scalePx)
                val p3 = project(v3, centerX, centerY, scalePx)

                partProjectedCenters.add(p1)
                partProjectedCenters.add(p2)
                partProjectedCenters.add(p3)

                val avgZ = (v1.z + v2.z + v3.z) / 3f
                // Simple directional lambertian-style shading in camera space
                val u = Vec3(v2.x - v1.x, v2.y - v1.y, v2.z - v1.z)
                val w = Vec3(v3.x - v1.x, v3.y - v1.y, v3.z - v1.z)
                val nx = u.y * w.z - u.z * w.y
                val ny = u.z * w.x - u.x * w.z
                val nz = u.x * w.y - u.y * w.x
                val nLen = hypot(hypot(nx, ny), nz).coerceAtLeast(0.0001f)
                val lightDot = ((nx * 0.3f + ny * 0.6f + nz * 0.7f) / nLen).coerceIn(-1f, 1f)
                val shade = (0.28f + 0.42f * ((lightDot + 1f) * 0.5f)).coerceIn(0.14f, 0.78f)

                val fillAlpha = if (isSelected) (0.34f * pulse) else (0.16f + shade * 0.14f)
                val strokeAlpha = if (isSelected) (0.95f * pulse) else (0.55f + shade * 0.35f)

                allTriangles.add(
                    ProjectedTriangle(
                        p1 = p1,
                        p2 = p2,
                        p3 = p3,
                        avgDepth = avgZ,
                        fillColor = accentColor.copy(alpha = fillAlpha),
                        strokeColor = accentColor.copy(alpha = strokeAlpha),
                        strokeWidth = if (isSelected) 2.4f else 1.3f
                    )
                )
            }

            if (partProjectedCenters.isNotEmpty()) {
                val avgX = partProjectedCenters.map { it.x }.average().toFloat()
                val avgY = partProjectedCenters.map { it.y }.average().toFloat()
                val maxR = partProjectedCenters.maxOf { hypot(it.x - avgX, it.y - avgY) }
                partScreenBounds[part.id] = ProjectedBounds(Offset(avgX, avgY), maxR)
            }
        }

        // Painter's algorithm sort: furthest depth drawn first
        allTriangles.sortBy { it.avgDepth }

        allTriangles.forEach { tri ->
            val path = Path().apply {
                moveTo(tri.p1.x, tri.p1.y)
                lineTo(tri.p2.x, tri.p2.y)
                lineTo(tri.p3.x, tri.p3.y)
                close()
            }
            drawPath(path = path, color = tri.fillColor)
            drawPath(
                path = path,
                color = tri.strokeColor,
                style = Stroke(width = tri.strokeWidth, cap = StrokeCap.Round)
            )
        }

        // Highlight target reticle on selected part
        selectedPartId?.let { id ->
            partScreenBounds[id]?.let { b ->
                val r = (b.radiusPx * 0.85f).coerceIn(24f, 76f)
                drawCircle(
                    color = Color(0xFFFFB020).copy(alpha = 0.7f * pulse),
                    radius = r,
                    center = b.center,
                    style = Stroke(width = 2.2f)
                )
                drawLine(
                    color = Color(0xFFFFB020),
                    start = Offset(b.center.x - r - 10f, b.center.y),
                    end = Offset(b.center.x - r + 4f, b.center.y),
                    strokeWidth = 2.2f
                )
                drawLine(
                    color = Color(0xFFFFB020),
                    start = Offset(b.center.x + r - 4f, b.center.y),
                    end = Offset(b.center.x + r + 10f, b.center.y),
                    strokeWidth = 2.2f
                )
            }
        }

        // Subtle animated horizontal hologram scanline
        val scanY = size.height * scanlineProgress
        drawLine(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, Color(0x5500E5FF), Color.Transparent)
            ),
            start = Offset(0f, scanY),
            end = Offset(size.width, scanY),
            strokeWidth = 2.5f
        )
    }

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xCC060B16))
                .border(1.dp, Color(0x6600E5FF), RoundedCornerShape(14.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { zoom = (zoom + 0.22f).coerceIn(0.55f, 2.2f) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("hologram_zoom_in_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Zoom in 3D hologram",
                    tint = Color(0xFF00E5FF)
                )
            }
            IconButton(
                onClick = { zoom = (zoom - 0.22f).coerceIn(0.55f, 2.2f) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("hologram_zoom_out_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Zoom out 3D hologram",
                    tint = Color(0xFF00E5FF)
                )
            }
            IconButton(
                onClick = {
                    yawDeg = 32f
                    pitchDeg = -18f
                    zoom = 1f
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("hologram_reset_view_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Reset 3D hologram rotation and zoom",
                    tint = Color(0xFF00E5FF)
                )
            }
        }
    }
}

private fun DrawScope.drawHologramPedestal(
    cx: Float,
    cy: Float,
    radius: Float,
    scanProgress: Float
) {
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x3300E5FF), Color(0x0D4F8BFF), Color.Transparent),
            center = Offset(cx, cy),
            radius = radius * 1.15f
        ),
        topLeft = Offset(cx - radius, cy - radius * 0.28f),
        size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 0.56f)
    )
    listOf(1.0f, 0.72f, 0.44f).forEachIndexed { idx, factor ->
        val r = radius * factor
        drawOval(
            color = Color(0xFF00E5FF).copy(alpha = 0.35f - idx * 0.08f),
            topLeft = Offset(cx - r, cy - r * 0.24f),
            size = androidx.compose.ui.geometry.Size(r * 2f, r * 0.48f),
            style = Stroke(width = 1.6f)
        )
    }
    val beamAlpha = 0.09f + 0.05f * sin(scanProgress * 2f * PI.toFloat())
    drawLine(
        color = Color(0xFF00E5FF).copy(alpha = beamAlpha),
        start = Offset(cx - radius * 0.85f, cy),
        end = Offset(cx - radius * 0.35f, cy * 0.25f),
        strokeWidth = 1.5f
    )
    drawLine(
        color = Color(0xFF00E5FF).copy(alpha = beamAlpha),
        start = Offset(cx + radius * 0.85f, cy),
        end = Offset(cx + radius * 0.35f, cy * 0.25f),
        strokeWidth = 1.5f
    )
}

private fun transformPoint(
    local: Vec3,
    sx: Float,
    sy: Float,
    sz: Float,
    prx: Float,
    pry: Float,
    prz: Float,
    px: Float,
    py: Float,
    pz: Float,
    worldYaw: Float,
    worldPitch: Float
): Vec3 {
    var x = local.x * sx * 0.5f
    var y = local.y * sy * 0.5f
    var z = local.z * sz * 0.5f

    // Part local rotation
    if (prx != 0f) {
        val c = cos(prx); val s = sin(prx)
        val ny = y * c - z * s
        val nz = y * s + z * c
        y = ny; z = nz
    }
    if (pry != 0f) {
        val c = cos(pry); val s = sin(pry)
        val nx = x * c + z * s
        val nz = -x * s + z * c
        x = nx; z = nz
    }
    if (prz != 0f) {
        val c = cos(prz); val s = sin(prz)
        val nx = x * c - y * s
        val ny = x * s + y * c
        x = nx; y = ny
    }

    // Translate in assembly space (Y-up -> screen Y-down inverted during projection)
    x += px
    y += py
    z += pz

    // World orbit yaw (around Y)
    val cy = cos(worldYaw); val syYaw = sin(worldYaw)
    val wx = x * cy + z * syYaw
    val wz = -x * syYaw + z * cy

    // World orbit pitch (around X)
    val cp = cos(worldPitch); val sp = sin(worldPitch)
    val wy = y * cp - wz * sp
    val fz = y * sp + wz * cp

    return Vec3(wx, wy, fz)
}

private fun project(v: Vec3, centerX: Float, centerY: Float, scalePx: Float): Offset {
    val cameraDist = 4.6f
    val denom = (cameraDist - v.z).coerceAtLeast(1.1f)
    val perspective = cameraDist / denom
    return Offset(
        x = centerX + v.x * scalePx * perspective,
        y = centerY - v.y * scalePx * perspective
    )
}

private fun parseSafeColor(hex: String, fallback: Color): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        fallback
    }
}

private fun buildMeshForShape(shape: HologramShape): List<Triple<Vec3, Vec3, Vec3>> {
    return when (shape) {
        HologramShape.BOX -> boxMesh()
        HologramShape.CYLINDER -> cylinderMesh(10)
        HologramShape.CONE -> coneMesh(10)
        HologramShape.SPHERE -> sphereMesh(6, 10)
        HologramShape.TORUS -> torusMesh(12, 6, 0.72f, 0.26f)
        HologramShape.CAPSULE -> capsuleMesh(8)
        HologramShape.PRISM -> cylinderMesh(6)
    }
}

private fun boxMesh(): List<Triple<Vec3, Vec3, Vec3>> {
    val v = arrayOf(
        Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f),
        Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f)
    )
    val quads = listOf(
        intArrayOf(0, 1, 2, 3), intArrayOf(4, 5, 6, 7),
        intArrayOf(0, 1, 5, 4), intArrayOf(2, 3, 7, 6),
        intArrayOf(0, 3, 7, 4), intArrayOf(1, 2, 6, 5)
    )
    return quads.flatMap { q ->
        listOf(
            Triple(v[q[0]], v[q[1]], v[q[2]]),
            Triple(v[q[0]], v[q[2]], v[q[3]])
        )
    }
}

private fun cylinderMesh(segments: Int): List<Triple<Vec3, Vec3, Vec3>> {
    val tris = mutableListOf<Triple<Vec3, Vec3, Vec3>>()
    val topCenter = Vec3(0f, 1f, 0f)
    val botCenter = Vec3(0f, -1f, 0f)
    for (i in 0 until segments) {
        val a1 = (2.0 * PI * i / segments).toFloat()
        val a2 = (2.0 * PI * (i + 1) / segments).toFloat()
        val t1 = Vec3(cos(a1), 1f, sin(a1))
        val t2 = Vec3(cos(a2), 1f, sin(a2))
        val b1 = Vec3(cos(a1), -1f, sin(a1))
        val b2 = Vec3(cos(a2), -1f, sin(a2))

        tris.add(Triple(topCenter, t1, t2))
        tris.add(Triple(botCenter, b2, b1))
        tris.add(Triple(t1, b1, b2))
        tris.add(Triple(t1, b2, t2))
    }
    return tris
}

private fun coneMesh(segments: Int): List<Triple<Vec3, Vec3, Vec3>> {
    val tris = mutableListOf<Triple<Vec3, Vec3, Vec3>>()
    val apex = Vec3(0f, 1f, 0f)
    val baseCenter = Vec3(0f, -1f, 0f)
    for (i in 0 until segments) {
        val a1 = (2.0 * PI * i / segments).toFloat()
        val a2 = (2.0 * PI * (i + 1) / segments).toFloat()
        val b1 = Vec3(cos(a1), -1f, sin(a1))
        val b2 = Vec3(cos(a2), -1f, sin(a2))
        tris.add(Triple(apex, b1, b2))
        tris.add(Triple(baseCenter, b2, b1))
    }
    return tris
}

private fun sphereMesh(latBands: Int, lonBands: Int): List<Triple<Vec3, Vec3, Vec3>> {
    val tris = mutableListOf<Triple<Vec3, Vec3, Vec3>>()
    for (lat in 0 until latBands) {
        val t1 = (PI * lat / latBands).toFloat()
        val t2 = (PI * (lat + 1) / latBands).toFloat()
        for (lon in 0 until lonBands) {
            val p1 = (2.0 * PI * lon / lonBands).toFloat()
            val p2 = (2.0 * PI * (lon + 1) / lonBands).toFloat()

            val a = Vec3(sin(t1) * cos(p1), cos(t1), sin(t1) * sin(p1))
            val b = Vec3(sin(t2) * cos(p1), cos(t2), sin(t2) * sin(p1))
            val c = Vec3(sin(t2) * cos(p2), cos(t2), sin(t2) * sin(p2))
            val d = Vec3(sin(t1) * cos(p2), cos(t1), sin(t1) * sin(p2))

            if (lat != 0) tris.add(Triple(a, b, d))
            if (lat != latBands - 1) tris.add(Triple(b, c, d))
        }
    }
    return tris
}

private fun torusMesh(
    majorSegs: Int,
    minorSegs: Int,
    majorR: Float,
    minorR: Float
): List<Triple<Vec3, Vec3, Vec3>> {
    val tris = mutableListOf<Triple<Vec3, Vec3, Vec3>>()
    fun pt(i: Int, j: Int): Vec3 {
        val u = (2.0 * PI * i / majorSegs).toFloat()
        val v = (2.0 * PI * j / minorSegs).toFloat()
        val r = majorR + minorR * cos(v)
        return Vec3(r * cos(u), minorR * sin(v), r * sin(u))
    }
    for (i in 0 until majorSegs) {
        for (j in 0 until minorSegs) {
            val a = pt(i, j)
            val b = pt(i + 1, j)
            val c = pt(i + 1, j + 1)
            val d = pt(i, j + 1)
            tris.add(Triple(a, b, c))
            tris.add(Triple(a, c, d))
        }
    }
    return tris
}

private fun capsuleMesh(segments: Int): List<Triple<Vec3, Vec3, Vec3>> {
    val tris = mutableListOf<Triple<Vec3, Vec3, Vec3>>()
    val topCap = Vec3(0f, 1.05f, 0f)
    val botCap = Vec3(0f, -1.05f, 0f)
    for (i in 0 until segments) {
        val a1 = (2.0 * PI * i / segments).toFloat()
        val a2 = (2.0 * PI * (i + 1) / segments).toFloat()
        val u1 = Vec3(cos(a1) * 0.75f, 0.55f, sin(a1) * 0.75f)
        val u2 = Vec3(cos(a2) * 0.75f, 0.55f, sin(a2) * 0.75f)
        val l1 = Vec3(cos(a1) * 0.75f, -0.55f, sin(a1) * 0.75f)
        val l2 = Vec3(cos(a2) * 0.75f, -0.55f, sin(a2) * 0.75f)
        tris.add(Triple(topCap, u1, u2))
        tris.add(Triple(u1, l1, l2))
        tris.add(Triple(u1, l2, u2))
        tris.add(Triple(botCap, l2, l1))
    }
    return tris
}
