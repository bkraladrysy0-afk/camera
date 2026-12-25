package com.example.media

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max

data class VisionDetectionResult(
    val hasPerson: Boolean = false,
    val hasObject: Boolean = false,
    val personCount: Int = 0,
    val objectCount: Int = 0,
    val largestTargetRatio: Float = 0f,
    val faceAnglePenalty: Float = 40f,
    val labels: List<String> = emptyList(),
)

/**
 * Fully offline bundled ML Kit engine combining Face Detection (human/person clarity & angle)
 * and Object Detection (general objects & proximity bounding box).
 */
class VisionDetectorEngine {

    private val mutex = Mutex()

    @Volatile
    private var closed = false

    private val faceDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.10f)
            .build()
        FaceDetection.getClient(options)
    }

    private val objectDetector: ObjectDetector by lazy {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        ObjectDetection.getClient(options)
    }

    suspend fun analyzeBitmap(bitmap: Bitmap): VisionDetectionResult {
        if (closed || bitmap.isRecycled || bitmap.width < 32 || bitmap.height < 32) {
            return VisionDetectionResult()
        }

        return mutex.withLock {
            if (closed || bitmap.isRecycled) return@withLock VisionDetectionResult()
            runCatching {
                val frameArea = (bitmap.width * bitmap.height).toFloat().coerceAtLeast(1f)
                val inputImage = InputImage.fromBitmap(bitmap, 0)

                val faces = processFaces(inputImage)
                val objects = processObjects(inputImage)

                var largestFaceRatio = 0f
                var bestAnglePenalty = 45f
                if (faces.isNotEmpty()) {
                    var bestFaceArea = 0f
                    for (face in faces) {
                        val area = (face.boundingBox.width().coerceAtLeast(0) *
                            face.boundingBox.height().coerceAtLeast(0)).toFloat()
                        if (area > bestFaceArea) {
                            bestFaceArea = area
                            // Lower penalty when facing the camera squarely
                            val yaw = abs(face.headEulerAngleY)
                            val roll = abs(face.headEulerAngleZ)
                            val pitch = abs(face.headEulerAngleX)
                            bestAnglePenalty = ((yaw * 1.4f) + (roll * 0.9f) + (pitch * 0.8f)).coerceIn(0f, 100f)
                        }
                    }
                    largestFaceRatio = (bestFaceArea / frameArea).coerceIn(0f, 1f)
                }

                var largestObjectRatio = 0f
                var hasPersonShapedObject = false
                val labels = mutableListOf<String>()
                for (obj in objects) {
                    val box = obj.boundingBox
                    val bw = box.width().coerceAtLeast(0).toFloat()
                    val bh = box.height().coerceAtLeast(0).toFloat()
                    val ratio = ((bw * bh) / frameArea).coerceIn(0f, 1f)
                    if (ratio > largestObjectRatio) {
                        largestObjectRatio = ratio
                    }
                    val aspect = if (bw > 0f) bh / bw else 0f
                    if (aspect >= 1.45f && ratio >= 0.08f) {
                        hasPersonShapedObject = true
                    }
                    obj.labels.firstOrNull()?.text?.let { label ->
                        if (label.isNotBlank() && label !in labels) {
                            labels.add(label)
                        }
                    }
                }

                val hasPerson = faces.isNotEmpty() || hasPersonShapedObject
                val personCount = if (faces.isNotEmpty()) faces.size else if (hasPersonShapedObject) 1 else 0
                val hasObject = objects.isNotEmpty()
                val largestRatio = max(largestFaceRatio, largestObjectRatio)

                VisionDetectionResult(
                    hasPerson = hasPerson,
                    hasObject = hasObject,
                    personCount = personCount,
                    objectCount = objects.size,
                    largestTargetRatio = largestRatio,
                    faceAnglePenalty = if (faces.isNotEmpty()) bestAnglePenalty else 50f,
                    labels = labels,
                )
            }.onFailure { err ->
                Log.w(TAG, "ML Kit analysis skipped frame", err)
            }.getOrDefault(VisionDetectionResult())
        }
    }

    private suspend fun processFaces(image: InputImage): List<Face> =
        suspendCancellableCoroutine { cont ->
            faceDetector.process(image)
                .addOnSuccessListener { list ->
                    if (cont.isActive) cont.resume(list)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    private suspend fun processObjects(image: InputImage): List<DetectedObject> =
        suspendCancellableCoroutine { cont ->
            objectDetector.process(image)
                .addOnSuccessListener { list ->
                    if (cont.isActive) cont.resume(list)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    fun close() {
        closed = true
        runCatching { faceDetector.close() }
        runCatching { objectDetector.close() }
    }

    companion object {
        private const val TAG = "VisionDetectorEngine"
    }
}
