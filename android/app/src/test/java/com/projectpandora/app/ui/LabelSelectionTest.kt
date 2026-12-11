package com.projectpandora.app.ui
import org.junit.Assert.*
import org.junit.Test
class LabelSelectionTest {
    @Test fun selectionLimitAllowsRemovalAndPreservesOtherIds() {
        val full=(1L..12L).toList()
        assertEquals(full,toggleLabelSelection(full,13L))
        assertEquals((2L..12L).toList(),toggleLabelSelection(full,1L))
        assertEquals(listOf(98L,2L),toggleLabelSelection(listOf(98L),2L))
    }
}
