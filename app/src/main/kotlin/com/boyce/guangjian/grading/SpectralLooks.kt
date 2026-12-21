package com.boyce.guangjian.grading

import android.content.res.AssetManager
import com.spectrafilm.engine.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.pow
import kotlin.math.roundToInt

/** One engine per render, shared across its strips. No native handles live in Compose state. */
internal class SpectralLooks(private val assets: AssetManager) {
    private val gate = Mutex()

    suspend fun render(stock: Stock, block: suspend (FilmPass) -> Unit) = gate.withLock {
        // All enabled film stages are pointwise. Metering or spatial effects would
        // make neighbouring strips disagree and change the look after cropping.
        val params = SpektraParams(
            filmProfile = stock.asset, printProfile = stock.paper,
            camera = CameraParams(autoExposure = false),
            filmRender = FilmRenderingParams(
                grain = GrainParams(active = false), halation = HalationParams(active = false),
                dirCouplers = DirCouplersParams(active = false), glare = GlareParams(active = false)),
            printRender = PrintRenderingParams(glare = GlareParams(active = false)),
            scanner = ScannerParams(unsharpMask = 0f to 0f),
        )
        SpektraEngine.fromAssets(assets).use { engine ->
            block(FilmPass { pixels, width, height ->
                simulate(engine, params, pixels, width, height)
            })
        }
    }

    private fun simulate(engine: SpektraEngine, params: SpektraParams, pixels: IntArray, width: Int, height: Int) {
        val count = width * height
        NativeBufferOwner.allocate(count * 12L).use { owner ->
            owner.acquireDataLease().use { lease ->
                val input = lease.data.asFloatBuffer()
                for (i in 0 until count) {
                    val p = pixels[i]
                    val r = linear[p ushr 16 and 255]
                    val g = linear[p ushr 8 and 255]
                    val b = linear[p and 255]
                    // Linear sRGB D65 to linear ProPhoto D50 (Bradford).
                    input.put(0.5290825f*r + 0.3303437f*g + 0.1405738f*b)
                    input.put(0.0982640f*r + 0.8734031f*g + 0.0283329f*b)
                    input.put(0.0167029f*r + 0.1176946f*g + 0.8656026f*b)
                }
            }
            owner.transferToLinearImage(width, height).use { input ->
                engine.simulate(input, params).use { output ->
                    check(output.width == width && output.height == height)
                    output.acquireDataLease().use { lease ->
                        val rgb = lease.data.asFloatBuffer()
                        for (i in 0 until count) {
                            pixels[i] = (channel(rgb.get()) shl 16) or (channel(rgb.get()) shl 8) or channel(rgb.get())
                        }
                    }
                }
            }
        }
    }

    private fun channel(value: Float) = (value * 255f).roundToInt().coerceIn(0, 255)

    private val linear = FloatArray(256) {
        val v = it / 255.0
        (if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)).toFloat()
    }
}
