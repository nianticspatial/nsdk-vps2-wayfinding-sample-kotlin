// Copyright 2026 Niantic Spatial.
package com.nianticspatial.nsdk.vps2e2e.vps2

import android.content.Context
import com.google.android.filament.Engine
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.nianticspatial.nsdk.AnchorTrackingState
import com.nianticspatial.nsdk.vps2e2e.createUnlitColorMaterial
import dev.romainguy.kotlin.math.Float3
import dev.romainguy.kotlin.math.Float4
import dev.romainguy.kotlin.math.Mat4
import io.github.sceneview.ar.node.PoseNode
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.node.CubeNode
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A wayfinding chevron trail pointing toward a VPS2 target anchor.
 *
 * Layout
 *   - 10 chevrons arranged along the root node's local -Z axis.
 *   - The frontmost (smallest) chevron sits at z = 0 (the root pivot).
 *   - The rearmost (largest) chevron trails toward -Z.
 *   - Each chevron is two [CubeNode] arms at ±45° in the XZ plane, opening toward +Z.
 *
 * The root's world transform is set each frame so that local -Z points toward the target
 * anchor. Combined with the layout above, the chevron trail leads from the camera's feet
 * toward the destination.
 *
 * Visibility:
 *   - Only shown during [AnchorTrackingState.LIMITED] tracking and when the squared
 *     distance from camera to anchor is > 4 m² (i.e. > 2 m).
 *
 * Ground height is derived from the accumulated horizontal ARCore planes (prefers
 * HORIZONTAL_UPWARD_FACING / floor planes). Falls back to camera Y - 1.0 m.
 */
class ChevronArrowNode(
    private val engine: Engine,
    private val materialLoader: MaterialLoader,
    private val context: Context,
) {
    val rootNode: PoseNode = PoseNode(engine = engine)

    // --- Configuration (mirrors ChevronGroupEntity.Configuration) ---
    private val count = 10
    private val baseArmLength = 0.26f
    private val baseArmThickness = 0.013f
    private val armDepth = 0.005f
    private val halfAngle = (Math.PI / 4).toFloat()   // 45°
    private val spacing = 0.20f
    private val tipSizeFraction = 0.75f

    init {
        buildChevrons()
        rootNode.isVisible = false
    }

    private fun buildChevrons() {
        val lastIndex = (count - 1).toFloat()

        for (i in 0 until count) {
            val t = if (lastIndex > 0f) i.toFloat() / lastIndex else 0f
            // Scale: rearmost (t=0) = 1.0, frontmost (t=1) = tipSizeFraction
            val scale = 1f - t * (1f - tipSizeFraction)
            val armLength = baseArmLength * scale
            val armThickness = baseArmThickness * scale
            // Opacity: rearmost = 0.25, frontmost = 1.0
            val alpha = 0.25f + 0.75f * t

            val material = createUnlitColorMaterial(
                context, materialLoader,
                androidx.compose.ui.graphics.Color.White.copy(alpha = alpha)
            )

            val half = halfAngle
            val cosH = cos(half)
            val sinH = sin(half)

            // Left arm — rotated +half around Y, flush butt joint: full length.
            val leftLength = armLength
            val leftPosX = -cosH * leftLength * 0.5f + sinH * armThickness * 0.5f
            val leftPosZ = sinH * leftLength * 0.5f + cosH * armThickness * 0.5f

            val leftArm = CubeNode(
                engine = engine,
                size = Float3(leftLength, armDepth, armThickness),
                center = Float3(0f, 0f, 0f),
                materialInstance = material,
            )
            // Rotation by +half around Y, then translate: column-major Mat4
            leftArm.transform = Mat4(
                Float4(cosH, 0f, -sinH, 0f),
                Float4(0f, 1f, 0f, 0f),
                Float4(sinH, 0f, cosH, 0f),
                Float4(leftPosX, 0f, leftPosZ, 1f),
            )

            // Right arm — rotated -half around Y; shorter to create flush butt joint.
            val rightLength = armLength - armThickness
            val rCenter = rightLength * 0.5f + armThickness
            val rightPosX = cosH * rCenter - sinH * armThickness * 0.5f
            val rightPosZ = sinH * rCenter + cosH * armThickness * 0.5f

            val rightArm = CubeNode(
                engine = engine,
                size = Float3(rightLength, armDepth, armThickness),
                center = Float3(0f, 0f, 0f),
                materialInstance = material,
            )
            // cos(-half) = cosH, sin(-half) = -sinH
            rightArm.transform = Mat4(
                Float4(cosH, 0f, sinH, 0f),
                Float4(0f, 1f, 0f, 0f),
                Float4(-sinH, 0f, cosH, 0f),
                Float4(rightPosX, 0f, rightPosZ, 1f),
            )

            // Chevron group node: pivot at local origin, trail extends along -Z.
            // t=0 (rearmost) → z = -(lastIndex * spacing), t=1 (frontmost) → z = 0
            val chevronZ = (t - 1f) * spacing * lastIndex
            val chevronNode = PoseNode(engine = engine)
            chevronNode.addChildNode(leftArm)
            chevronNode.addChildNode(rightArm)
            chevronNode.transform = Mat4(
                Float4(1f, 0f, 0f, 0f),
                Float4(0f, 1f, 0f, 0f),
                Float4(0f, 0f, 1f, 0f),
                Float4(0f, 0f, chevronZ, 1f),
            )
            rootNode.addChildNode(chevronNode)
        }
    }

    /**
     * Called every frame to reposition and re-orient the chevron trail.
     *
     * @param cameraPose       Current camera display-oriented pose.
     * @param anchorMatrix     Column-major 4×4 world transform of the target anchor.
     * @param state            Current tracking state of the anchor.
     * @param horizontalPlanes Accumulated list of tracked horizontal ARCore planes.
     */
    fun update(
        cameraPose: Pose,
        anchorMatrix: FloatArray,
        state: AnchorTrackingState,
        horizontalPlanes: List<Plane>,
    ) {
        // Only shown during coarse (LIMITED) tracking.
        if (state != AnchorTrackingState.LIMITED) {
            rootNode.isVisible = false
            return
        }

        val ct = cameraPose.translation
        val cameraX = ct[0]
        val cameraY = ct[1]
        val cameraZ = ct[2]

        val anchorX = anchorMatrix[12]
        val anchorY = anchorMatrix[13]
        val anchorZ = anchorMatrix[14]

        // Hide if within 2 m of the anchor.
        val dx = anchorX - cameraX
        val dy = anchorY - cameraY
        val dz = anchorZ - cameraZ
        val distSq = dx * dx + dy * dy + dz * dz
        if (distSq <= 4f) {
            rootNode.isVisible = false
            return
        }

        // Ground Y: find horizontal planes below the camera; prefer floor-classified planes.
        val planesBelow = horizontalPlanes.filter { plane ->
            plane.centerPose.translation[1] < cameraY - 0.3f
        }
        val floorPlane = planesBelow
            .filter { it.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
            .maxByOrNull { it.centerPose.translation[1] }
        val fallbackPlane = planesBelow.maxByOrNull { it.centerPose.translation[1] }
        val groundY = when {
            floorPlane != null -> floorPlane.centerPose.translation[1] + 0.01f
            fallbackPlane != null -> fallbackPlane.centerPose.translation[1] + 0.01f
            else -> cameraY - 1.0f
        }

        // Direction toward anchor in the XZ plane (horizontal).
        val toPoiX = anchorX - cameraX
        val toPoiZ = anchorZ - cameraZ
        val toPoiLen = sqrt((toPoiX * toPoiX + toPoiZ * toPoiZ).toDouble()).toFloat()
        if (toPoiLen < 0.001f) return
        val ndX = toPoiX / toPoiLen
        val ndZ = toPoiZ / toPoiLen

        // Build world transform so local -Z points toward the anchor:
        //   local +Z = (-ndX, 0, -ndZ)   (away from anchor)
        //   local +X = worldUp × local+Z = (-ndZ, 0, ndX)
        //   local +Y = world Y (no tilt)
        rootNode.worldTransform = Mat4(
            Float4(-ndZ, 0f, ndX, 0f),           // column 0: right (+X axis)
            Float4(0f, 1f, 0f, 0f),              // column 1: up (+Y axis)
            Float4(-ndX, 0f, -ndZ, 0f),          // column 2: +Z (away from POI; -Z = toward POI)
            Float4(cameraX, groundY, cameraZ, 1f), // column 3: translation
        )
        rootNode.isVisible = true
    }

    fun destroy() {
        rootNode.destroy()
    }
}
