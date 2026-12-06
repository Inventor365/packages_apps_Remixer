/*
 * Copyright (C) 2025-2026 AxionOS
 * Copyright (C) 2024-2026 Lunaris OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.resurrection.settings.depth

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.NioUtils
import java.nio.channels.FileChannel
import java.util.concurrent.CancellationException
import kotlin.math.min
import kotlin.math.roundToInt
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

private const val TAG = "PortraitSegmenter"

private const val RAID_MODEL = "mobile_bg_removal_mosaic_dm1_w_metadata.f16.tflite"
private const val DEEP_MATTING_MODEL = "deep_matting.tflite"

/**
 * Google's Magic Portrait wallpaper app, which ships these models. They are read from its APK in
 * place: never copied, cached, hosted or downloaded.
 */
private const val MODELS_PACKAGE = "com.google.android.apps.magicportrait"
private const val MAX_MODEL_BYTES = 64 shl 20

/** RAID's second output is the mask; the first is a quality score. */
private const val RAID_MASK_OUTPUT = 1

/** A subject covers at least this share of the photo. */
private const val MIN_SUBJECT_SHARE = 0.005f

/**
 * Finds the subject of a photo and returns its alpha only: the studio takes its colour from the
 * wallpaper. RAID gives a coarse mask, deep matting refines its edges. Runs on the CPU, one
 * interpreter at a time, and keeps nothing loaded between runs.
 */
class PortraitSegmenter(private val context: Context) {

    private val lock = Any()
    private var running: Interpreter? = null
    @Volatile private var cancelled = false

    // CPU only: no GPU delegate, no NNAPI. XNNPACK is used when the runtime has it.
    private val interpreterOptions = Interpreter.Options()
        .setNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
        .setUseNNAPI(false)
        .setCancellable(true)

    /** A mask of values 0..1, row by row. */
    private class Mask(val width: Int, val height: Int, val values: FloatArray)

    /** One model's interpreter and the direct buffers of its run, freed together. */
    private class Run(val interpreter: Interpreter) {
        val buffers = ArrayList<ByteBuffer>()

        fun direct(bytes: Int): ByteBuffer =
            ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).also { buffers.add(it) }
    }

    companion object {
        /** The longest model input side: a photo this big on its short side loses nothing. */
        const val SOURCE_EDGE = 768

        /** True when Magic Portrait is a system app, enabled for this user, with its models. */
        @JvmStatic
        fun isAvailable(context: Context): Boolean =
            modelAssets(context)?.let { hasModel(it, RAID_MODEL) } ?: false

        /**
         * Magic Portrait's assets, from a system copy only: Settings runs as system and must not
         * parse flatbuffers from an app anyone could install under that name.
         */
        private fun modelAssets(context: Context): AssetManager? {
            return try {
                val info = context.packageManager.getApplicationInfo(MODELS_PACKAGE,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY.toLong()))
                if (!info.enabled || (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                    return null
                }
                val app = context.createPackageContext(MODELS_PACKAGE, 0)
                if ((app.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0) null
                else app.assets
            } catch (e: PackageManager.NameNotFoundException) {
                null
            } catch (e: RuntimeException) {
                null
            }
        }

        private fun hasModel(assets: AssetManager, fileName: String): Boolean = try {
            assets.open(fileName, AssetManager.ACCESS_STREAMING).close()
            true
        } catch (e: IOException) {
            false
        }
    }

    val isCancelled: Boolean
        get() = cancelled

    /** Stops a run from another thread; [segment] returns null as soon as it can. */
    fun cancel() {
        synchronized(lock) {
            cancelled = true
            running?.setCancelled(true)
        }
    }

    /**
     * The subject's alpha for [bitmap], as an ALPHA_8 mask at the model's size with the whole
     * photo squeezed into it: scale it back over the photo. Null when nothing stands out or the
     * run was cancelled. Every interpreter and buffer is freed again when this returns.
     */
    @Throws(IOException::class)
    fun segment(bitmap: Bitmap): Bitmap? {
        val assets = modelAssets(context) ?: throw IOException("Magic Portrait models not available")
        try {
            val coarse = runRaid(assets, bitmap)
            if (solidShare(coarse) < MIN_SUBJECT_SHARE) return null
            if (!hasModel(assets, DEEP_MATTING_MODEL)) return fallbackAlpha(coarse)
            val matte = try {
                runMatting(assets, bitmap, coarse)
            } catch (e: RuntimeException) {
                if (cancelled) return null
                Log.w(TAG, "Deep matting failed, keeping the coarse mask", e)
                return fallbackAlpha(coarse)
            } catch (e: IOException) {
                Log.w(TAG, "Deep matting failed, keeping the coarse mask", e)
                return fallbackAlpha(coarse)
            }
            return matteAlpha(matte)
        } catch (e: RuntimeException) {
            if (cancelled) return null
            throw e
        }
    }

    private fun checkCancelled() {
        if (cancelled) throw CancellationException()
    }

    /**
     * Runs [block] on an interpreter for [fileName], then closes it and frees the model and the
     * run's buffers at once rather than at some later GC.
     */
    private fun <T> withModel(assets: AssetManager, fileName: String, block: (Run) -> T): T {
        checkCancelled()
        val model = loadModel(assets, fileName)
        var run: Run? = null
        try {
            val current = Run(Interpreter(model, interpreterOptions))
            run = current
            synchronized(lock) {
                checkCancelled()
                running = current.interpreter
            }
            return block(current)
        } finally {
            synchronized(lock) { running = null }
            run?.interpreter?.close()
            run?.buffers?.forEach(NioUtils::freeDirectBuffer)
            NioUtils.freeDirectBuffer(model)
        }
    }

    /**
     * A model straight from Magic Portrait's APK: a stored one is mapped in place, a compressed
     * one is inflated into a direct buffer.
     */
    private fun loadModel(assets: AssetManager, fileName: String): ByteBuffer {
        try {
            assets.openFd(fileName).use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    return input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset,
                        fd.declaredLength)
                }
            }
        } catch (e: FileNotFoundException) {
            // Compressed in the APK, so there is no descriptor for it.
        }
        assets.open(fileName, AssetManager.ACCESS_STREAMING).use { input ->
            val size = input.available()
            if (size <= 0 || size > MAX_MODEL_BYTES) {
                throw IOException("$fileName: bad size $size")
            }
            val model = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            try {
                val chunk = ByteArray(1 shl 16)
                while (model.hasRemaining()) {
                    val read = input.read(chunk, 0, min(chunk.size, model.remaining()))
                    if (read < 0) throw IOException("$fileName: short read")
                    model.put(chunk, 0, read)
                }
            } catch (e: IOException) {
                NioUtils.freeDirectBuffer(model)
                throw e
            }
            model.rewind()
            return model
        }
    }

    /** RAID: the coarse mask, from the photo as 0..255 RGB. */
    private fun runRaid(assets: AssetManager, bitmap: Bitmap): Mask =
        withModel(assets, RAID_MODEL) { run ->
            val raid = run.interpreter
            val shape = imageShape(raid, 0, 3)
            val input = imageInput(run, bitmap, shape[2], shape[1], 1f)
            val outputs = outputs(run)
            checkCancelled()
            raid.runForMultipleInputsOutputs(arrayOf<Any>(input), outputs)
            maskOutput(raid, RAID_MASK_OUTPUT, outputs)
        }

    /** Deep matting: the coarse mask refined along the photo's edges, from 0..1 RGB. */
    private fun runMatting(assets: AssetManager, bitmap: Bitmap, coarse: Mask): Mask =
        withModel(assets, DEEP_MATTING_MODEL) { run ->
            val matting = run.interpreter
            val imageShape = imageShape(matting, 0, 3)
            val maskShape = imageShape(matting, 1, 1)
            val image = imageInput(run, bitmap, imageShape[2], imageShape[1], 1f / 255f)
            val mask = maskInput(run, coarse, maskShape[2], maskShape[1])
            val outputs = outputs(run)
            checkCancelled()
            matting.runForMultipleInputsOutputs(arrayOf<Any>(image, mask), outputs)
            maskOutput(matting, 0, outputs)
        }

    /** An input's [1, height, width, channels] float shape; anything else is a changed model. */
    private fun imageShape(interpreter: Interpreter, index: Int, channels: Int): IntArray {
        val tensor = interpreter.getInputTensor(index)
        val shape = tensor.shape()
        if (tensor.dataType() != DataType.FLOAT32 || shape.size != 4 || shape[0] != 1 ||
            shape[1] <= 0 || shape[2] <= 0 || shape[3] != channels) {
            throw IOException("Unexpected input ${shape.contentToString()}")
        }
        return shape
    }

    /** A direct buffer for every output, sized as the model says. */
    private fun outputs(run: Run): HashMap<Int, Any> {
        val outputs = HashMap<Int, Any>()
        for (i in 0 until run.interpreter.outputTensorCount) {
            outputs[i] = run.direct(run.interpreter.getOutputTensor(i).numBytes())
        }
        return outputs
    }

    private fun maskOutput(interpreter: Interpreter, index: Int, outputs: Map<Int, Any>): Mask {
        val tensor = interpreter.getOutputTensor(index)
        val shape = tensor.shape()
        if (tensor.dataType() != DataType.FLOAT32 || shape.size != 4 || shape[3] != 1) {
            throw IOException("Unexpected output ${shape.contentToString()}")
        }
        val buffer = outputs[index] as ByteBuffer
        buffer.rewind()
        val values = FloatArray(shape[1] * shape[2])
        buffer.asFloatBuffer().get(values)
        return Mask(shape[2], shape[1], values)
    }

    /** [bitmap] squeezed to [width] x [height] as float RGB, times [scale]. */
    private fun imageInput(run: Run, bitmap: Bitmap, width: Int, height: Int,
            scale: Float): ByteBuffer {
        val scaled = squeeze(bitmap, width, height)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) scaled.recycle()
        val input = run.direct(pixels.size * 3 * 4)
        for (p in pixels) {
            input.putFloat(((p shr 16) and 0xFF) * scale)
            input.putFloat(((p shr 8) and 0xFF) * scale)
            input.putFloat((p and 0xFF) * scale)
        }
        input.rewind()
        return input
    }

    /** The coarse mask as 8 bits, scaled to the matting input, back to 0..1. */
    private fun maskInput(run: Run, coarse: Mask, width: Int, height: Int): ByteBuffer {
        val small = alphaBitmap(coarse.width, coarse.height) { i ->
            (coarse.values[i] * 255f).coerceIn(0f, 255f).toInt()
        }
        val scaled = Bitmap.createScaledBitmap(small, width, height, true)
        if (scaled !== small) small.recycle()
        val bytes = alphaBytes(scaled)
        val stride = scaled.rowBytes
        scaled.recycle()
        val input = run.direct(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                input.putFloat((bytes[y * stride + x].toInt() and 0xFF) / 255f)
            }
        }
        input.rewind()
        return input
    }

    /**
     * [bitmap] at exactly [width] x [height]. It is halved while over twice as big, so each step
     * averages pixels instead of skipping them, then filtered to size.
     */
    private fun squeeze(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        var current = bitmap
        while (current.width >= width * 2 || current.height >= height * 2) {
            val w = if (current.width >= width * 2) current.width / 2 else current.width
            val h = if (current.height >= height * 2) current.height / 2 else current.height
            val half = Bitmap.createScaledBitmap(current, w, h, true)
            if (current !== bitmap) current.recycle()
            current = half
        }
        if (current.width == width && current.height == height) return current
        val exact = Bitmap.createScaledBitmap(current, width, height, true)
        if (current !== bitmap && current !== exact) current.recycle()
        return exact
    }

    private fun solidShare(mask: Mask): Float {
        var solid = 0
        for (v in mask.values) if (v >= 0.5f) solid++
        return solid / mask.values.size.toFloat()
    }

    /** The matte as alpha; confident pixels (over 0.99) are made solid. */
    private fun matteAlpha(matte: Mask): Bitmap? {
        var solid = 0
        val alpha = alphaBitmap(matte.width, matte.height) { i ->
            val f = matte.values[i]
            val a = if (f > 0.99f) 255 else (f * 255f).roundToInt().coerceIn(0, 255)
            if (a >= 128) solid++
            a
        }
        if (solid < MIN_SUBJECT_SHARE * matte.values.size) {
            alpha.recycle()
            return null
        }
        return alpha
    }

    /** RAID alone: near-certain values snapped, faint ones dropped and the edge eroded by 1 px. */
    private fun fallbackAlpha(coarse: Mask): Bitmap {
        val w = coarse.width
        val h = coarse.height
        val alpha = IntArray(w * h)
        for (i in alpha.indices) {
            val raw = coarse.values[i]
            val v = when {
                raw < 0.05f -> 0f
                raw > 0.95f -> 1f
                else -> raw
            }
            val a = (v.coerceIn(0f, 1f) * 255f).roundToInt()
            alpha[i] = if (a < 25) 0 else a
        }
        return alphaBitmap(w, h) { i ->
            val x = i % w
            val y = i / w
            var minA = alpha[i]
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx in 0 until w && ny in 0 until h) minA = min(minA, alpha[ny * w + nx])
                }
            }
            minA
        }
    }

    /** An ALPHA_8 bitmap with [value] (0..255) for each pixel index, row by row. */
    private inline fun alphaBitmap(width: Int, height: Int, value: (Int) -> Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val stride = bitmap.rowBytes
        val bytes = ByteArray(stride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                bytes[y * stride + x] = value(y * width + x).toByte()
            }
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        return bitmap
    }

    private fun alphaBytes(bitmap: Bitmap): ByteArray {
        val bytes = ByteArray(bitmap.rowBytes * bitmap.height)
        bitmap.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        return bytes
    }
}
