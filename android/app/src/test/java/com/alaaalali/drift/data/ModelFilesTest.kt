package com.alaaalali.drift.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelFilesTest {

    @Test
    fun removesOnlyIncompleteDownloadsOfOurs() {
        val files = listOf("ggml-small-q5_1.bin", "ggml-small-q5_1.bin.part", "ggml-medium.bin", "notes.txt")
        // The user's other model and unrelated files must survive.
        assertEquals(listOf("ggml-small-q5_1.bin.part"), leftoverModelFiles(files, "ggml-small-q5_1.bin"))
    }

    @Test
    fun keepsEverythingWhenThereIsNothingIncomplete() {
        assertEquals(
            emptyList<String>(),
            leftoverModelFiles(listOf("ggml-small-q5_1.bin", "ggml-medium.bin"), "ggml-small-q5_1.bin"),
        )
    }
}
