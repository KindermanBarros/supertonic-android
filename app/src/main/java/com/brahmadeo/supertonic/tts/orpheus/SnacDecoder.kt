package com.brahmadeo.supertonic.tts.orpheus

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.LongBuffer
import java.io.File

object SnacCodes {
    fun unpack(tokens: IntArray): List<LongArray> {
        require(tokens.isNotEmpty() && tokens.size % 7 == 0)
        val frames = tokens.size / 7
        val levels = listOf(LongArray(frames), LongArray(frames * 2), LongArray(frames * 4))
        for (frame in 0 until frames) {
            val c = LongArray(7) { i ->
                val code = tokens[frame * 7 + i] - 128266 - i * 4096
                require(code in 0..4095) { "Invalid SNAC code at frame $frame, position $i" }
                code.toLong()
            }
            levels[0][frame] = c[0]
            levels[1][frame * 2] = c[1]
            levels[1][frame * 2 + 1] = c[4]
            intArrayOf(2,3,5,6).forEachIndexed { i, p -> levels[2][frame * 4 + i] = c[p] }
        }
        return levels
    }
}

object SnacDecoder {
    const val SAMPLE_RATE = 24000
    fun decode(model: File, tokens: IntArray): ShortArray {
        val codes = SnacCodes.unpack(tokens)
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            env.createSession(model.absolutePath, options).use { session ->
                val expected = listOf("codes_0", "codes_1", "codes_2")
                val names = if (session.inputNames == expected.toSet()) expected else {
                    val byLevel = (0..2).map { level ->
                        session.inputNames.singleOrNull { it.endsWith("_$level") || it == "codes$level" }
                    }
                    require(byLevel.all { it != null } && session.inputNames.size == 3) {
                        "Unexpected SNAC inputs: ${session.inputNames}"
                    }
                    byLevel.filterNotNull()
                }
                val tensors = mutableListOf<OnnxTensor>()
                try {
                    for (code in codes) tensors.add(OnnxTensor.createTensor(env, LongBuffer.wrap(code), longArrayOf(1, code.size.toLong())))
                    session.run(names.zip(tensors).toMap()).use { result ->
                        val output = result[0] as? OnnxTensor ?: error("SNAC output is not a tensor")
                        val buffer = output.floatBuffer ?: error("SNAC output is not float32")
                        val audio = FloatArray(buffer.remaining()).also { buffer.get(it) }
                        require(audio.isNotEmpty() && audio.all { it.isFinite() })
                        return ShortArray(audio.size) { (audio[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                    }
                } finally { tensors.forEach { it.close() } }
            }
        }
    }
}
