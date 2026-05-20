// Copyright 2026 Niantic Spatial.
package com.nianticspatial.nsdk.vps2e2e.vps2

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.RenderableManager
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.ar.core.Pose
import com.nianticspatial.nsdk.AnchorTrackingState
import dev.romainguy.kotlin.math.Float4
import dev.romainguy.kotlin.math.Mat4
import io.github.sceneview.ar.node.PoseNode
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.node.MeshNode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * A billboard destination marker: a 2 m × 2 m textured quad whose local +Z always faces the
 * camera (billboard behaviour updated each frame via [update]).
 *
 * The texture is a programmatically-generated 256×256 bitmap: white circle border with a
 * location-pin shape inside.
 *
 *   - Clamped to 40 m horizontal distance from the camera.
 *   - Placed at anchor Y + 1.4 m (eye-level offset).
 *
 * Visibility:
 *   - Hidden when [AnchorTrackingState.NOT_TRACKED].
 *   - Shown for LIMITED and TRACKED states.
 */
class DestinationMarkerNode(
    private val engine: Engine,
    private val materialLoader: MaterialLoader,
) {
    val rootNode: PoseNode = PoseNode(engine = engine)

    private var meshNode: MeshNode? = null
    private var markerTexture: Texture? = null

    init {
        buildMarker()
        rootNode.isVisible = false
    }

    private fun buildMarker() {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.WHITE

        // Outer circle border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 14f
        val circleRadius = size / 2f - 9f
        canvas.drawCircle(size / 2f, size / 2f, circleRadius, paint)

        // Location pin — filled circle (head of the pin)
        paint.style = Paint.Style.FILL
        val pinRadius = size * 0.22f
        val pinCenterX = size / 2f
        val pinCenterY = size * 0.36f
        canvas.drawCircle(pinCenterX, pinCenterY, pinRadius, paint)

        // Location pin — filled triangle (tail/point of the pin)
        val path = Path()
        val baseHalfWidth = pinRadius * 0.65f
        val baseY = pinCenterY + pinRadius * 0.55f
        val tipY = size * 0.82f
        path.moveTo(pinCenterX - baseHalfWidth, baseY)
        path.lineTo(pinCenterX + baseHalfWidth, baseY)
        path.lineTo(pinCenterX, tipY)
        path.close()
        canvas.drawPath(path, paint)

        // Upload bitmap to a Filament texture.
        val tex = Texture.Builder()
            .width(size)
            .height(size)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .levels(1)
            .build(engine)

        val byteBuffer = ByteBuffer.allocateDirect(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(byteBuffer)
        byteBuffer.rewind()

        tex.setImage(
            engine, 0,
            Texture.PixelBufferDescriptor(byteBuffer, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
        markerTexture = tex
        bitmap.recycle()

        val materialInstance = materialLoader.createImageInstance(tex, TextureSampler())

        // Build a flat quad mesh (2 m × 2 m) in the XY plane.
        // UV origin (0,0) is top-left; flip V so the pin points upward.
        val h = 1.0f
        val positions = floatArrayOf(
            -h, -h, 0f,   // 0: bottom-left
             h, -h, 0f,   // 1: bottom-right
             h,  h, 0f,   // 2: top-right
            -h,  h, 0f,   // 3: top-left
        )
        val uvs = floatArrayOf(
            0f, 1f,   // 0
            1f, 1f,   // 1
            1f, 0f,   // 2
            0f, 0f,   // 3
        )
        val indices = intArrayOf(0, 1, 2, 0, 2, 3)

        val vStride = 3 * 4
        val uvStride = 2 * 4

        val vbb = ByteBuffer.allocateDirect(4 * vStride).order(ByteOrder.nativeOrder())
        positions.forEach { vbb.putFloat(it) }
        vbb.rewind()

        val uvbb = ByteBuffer.allocateDirect(4 * uvStride).order(ByteOrder.nativeOrder())
        uvs.forEach { uvbb.putFloat(it) }
        uvbb.rewind()

        val ibb = ByteBuffer.allocateDirect(6 * 4).order(ByteOrder.nativeOrder())
        indices.forEach { ibb.putInt(it) }
        ibb.rewind()

        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(4)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, vStride)
            .attribute(VertexBuffer.VertexAttribute.UV0, 1, VertexBuffer.AttributeType.FLOAT2, 0, uvStride)
            .build(engine)
        vb.setBufferAt(engine, 0, vbb)
        vb.setBufferAt(engine, 1, uvbb)

        val ib = IndexBuffer.Builder()
            .indexCount(6)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, ibb)

        val node = MeshNode(
            engine = engine,
            primitiveType = RenderableManager.PrimitiveType.TRIANGLES,
            vertexBuffer = vb,
            indexBuffer = ib,
            boundingBox = Box(0f, 0f, 0f, h, h, 0.001f),
            materialInstance = materialInstance,
        )
        rootNode.addChildNode(node)
        meshNode = node
    }

    /**
     * Called every frame to reposition and re-orient the marker.
     *
     * @param cameraPose  Current camera display-oriented pose (ARCore Pose).
     * @param anchorMatrix  Column-major 4×4 world transform of the target anchor.
     * @param state  Current tracking state of the target anchor.
     */
    fun update(cameraPose: Pose, anchorMatrix: FloatArray, state: AnchorTrackingState) {
        if (state == AnchorTrackingState.NOT_TRACKED) {
            rootNode.isVisible = false
            return
        }
        rootNode.isVisible = true

        // Anchor world position (column 3 of the 4×4 column-major matrix)
        val anchorX = anchorMatrix[12]
        val anchorY = anchorMatrix[13]
        val anchorZ = anchorMatrix[14]

        val ct = cameraPose.translation
        val cameraX = ct[0]
        val cameraY = ct[1]
        val cameraZ = ct[2]

        // Horizontal distance; clamp marker to 40 m from the camera.
        val dx = anchorX - cameraX
        val dz = anchorZ - cameraZ
        val hDist = sqrt((dx * dx + dz * dz).toDouble()).toFloat()
        val markerX: Float
        val markerZ: Float
        if (hDist < 0.001f || hDist <= 40f) {
            markerX = anchorX
            markerZ = anchorZ
        } else {
            markerX = cameraX + (dx / hDist) * 40f
            markerZ = cameraZ + (dz / hDist) * 40f
        }
        val markerY = anchorY + 1.4f

        // Billboard: make local +Z face the camera.
        val toCamX = cameraX - markerX
        val toCamY = cameraY - markerY
        val toCamZ = cameraZ - markerZ
        val camDist = sqrt((toCamX * toCamX + toCamY * toCamY + toCamZ * toCamZ).toDouble()).toFloat()
        if (camDist < 0.001f) return
        // Forward = unit vector from marker toward camera (local +Z)
        val fwdX = toCamX / camDist
        val fwdY = toCamY / camDist
        val fwdZ = toCamZ / camDist

        // Right = worldUp × forward; fall back to (1,0,0) if near-vertical.
        // worldUp = (0, 1, 0) so cross(worldUp, fwd) = (-fwdZ, 0, fwdX)
        val rightX = -fwdZ
        val rightY = 0f
        val rightZ = fwdX
        val rightLen = sqrt((rightX * rightX + rightZ * rightZ).toDouble()).toFloat()
        val rX: Float
        val rZ: Float
        if (rightLen > 0.001f) {
            rX = rightX / rightLen
            rZ = rightZ / rightLen
        } else {
            rX = 1f
            rZ = 0f
        }
        // Up = forward × right
        val upX = fwdY * rZ - fwdZ * 0f    // fwdY*rZ - fwdZ*rY (rY=0)
        val upY = fwdZ * rX - fwdX * rZ
        val upZ = fwdX * 0f - fwdY * rX    // fwdX*rY - fwdY*rX (rY=0)

        // Column-major Mat4: columns are (right, up, forward, translation).
        rootNode.worldTransform = Mat4(
            Float4(rX, rightY, rZ, 0f),
            Float4(upX, upY, upZ, 0f),
            Float4(fwdX, fwdY, fwdZ, 0f),
            Float4(markerX, markerY, markerZ, 1f),
        )
    }

    fun destroy() {
        meshNode?.destroy()
        markerTexture?.let { engine.destroyTexture(it) }
    }
}
