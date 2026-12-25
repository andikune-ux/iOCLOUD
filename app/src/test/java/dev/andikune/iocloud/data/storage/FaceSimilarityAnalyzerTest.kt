package dev.andikune.iocloud.data.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceSimilarityAnalyzerTest {
    @Test
    fun identicalNormalizedEmbeddingsHaveSimilarityOne() {
        val vector = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)
        assertEquals(1f, FaceSimilarityAnalyzer.cosine(vector, vector), 0.0001f)
    }

    @Test
    fun orthogonalEmbeddingsHaveZeroSimilarity() {
        assertEquals(
            0f,
            FaceSimilarityAnalyzer.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)),
            0.0001f
        )
    }

    @Test
    fun embeddingsWithDifferentDimensionsDoNotMatch() {
        assertEquals(
            -1f,
            FaceSimilarityAnalyzer.cosine(floatArrayOf(1f, 0f), floatArrayOf(1f)),
            0.0001f
        )
    }
}
