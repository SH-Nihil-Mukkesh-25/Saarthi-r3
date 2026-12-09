package ai.saarthi.perception.ocr

import java.io.File

/**
 * Greedy CTC decoder for PP-OCRv5 recognition outputs using each model's own character dictionary.
 *
 * Index convention (matching PaddleOCR / `ncnn/examples/ppocrv5.cpp`):
 * - `0` is the CTC blank token.
 * - `1..dictionary.size` map to `dictionary[idx - 1]`.
 * - An optional trailing space token at `dictionary.size + 1` decodes to `" "`.
 */
object CtcDecoder {
    const val DEFAULT_MIN_CONFIDENCE = 0.5f

    data class DecodedLine(
        val text: String,
        val confidence: Float,
    )

    fun loadDictionary(file: File): List<String> {
        if (!file.isFile) return emptyList()
        return file.readLines(Charsets.UTF_8)
    }

    /**
     * Decodes `[token_0, prob_0, token_1, prob_1, ...]` pairs emitted by [OcrNativeBackend.recognize].
     * Returns null when no characters are decoded or mean confidence is below [minConfidence].
     */
    fun decodePairs(
        tokenProbPairs: FloatArray,
        dictionary: List<String>,
        minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
    ): DecodedLine? {
        if (tokenProbPairs.size < 2 || dictionary.isEmpty()) return null
        val sb = StringBuilder()
        var lastToken = -1
        var probSum = 0.0
        var count = 0

        var i = 0
        while (i + 1 < tokenProbPairs.size) {
            val token = tokenProbPairs[i].toInt()
            val prob = tokenProbPairs[i + 1].coerceIn(0f, 1f)
            i += 2

            if (token == lastToken) continue
            lastToken = token
            if (token <= 0) continue

            val dictIdx = token - 1
            val ch = when {
                dictIdx < dictionary.size -> dictionary[dictIdx]
                dictIdx == dictionary.size -> " "
                else -> continue
            }
            sb.append(ch)
            probSum += prob
            count++
        }

        if (count == 0) return null
        val text = sb.toString().trim()
        if (text.isEmpty()) return null
        val confidence = (probSum / count).toFloat()
        if (confidence < minConfidence) return null
        return DecodedLine(text, confidence)
    }

    /**
     * Convenience helper for direct probability/logit matrices (`timesteps x vocabSize`).
     */
    fun decodeMatrix(
        probs: FloatArray,
        timesteps: Int,
        vocabSize: Int,
        dictionary: List<String>,
        minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
    ): DecodedLine? {
        if (timesteps <= 0 || vocabSize <= 0 || probs.size < timesteps * vocabSize) return null
        val pairs = FloatArray(timesteps * 2)
        for (t in 0 until timesteps) {
            val offset = t * vocabSize
            var bestIdx = 0
            var bestProb = probs[offset]
            for (c in 1 until vocabSize) {
                val p = probs[offset + c]
                if (p > bestProb) {
                    bestProb = p
                    bestIdx = c
                }
            }
            pairs[t * 2] = bestIdx.toFloat()
            pairs[t * 2 + 1] = bestProb
        }
        return decodePairs(pairs, dictionary, minConfidence)
    }
}
