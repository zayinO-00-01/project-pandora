package com.projectpandora.app.ui

import com.projectpandora.app.data.WorkLabel
import org.junit.Assert.*
import org.junit.Test

class HistoricalLabelsTest {
    @Test fun selectedArchivedLabelsKeepDistinctNamesColorsAndOrder() {
        val oldA=WorkLabel(1,"参访","#285A59",false)
        val oldB=WorkLabel(2,"年卡","#F3CCA8",false)
        assertEquals(listOf(oldB,oldA),resolveSelectedLabels(emptyList(),listOf(oldA,oldB),listOf(2,1)))
    }
    @Test fun activeMetadataWinsButMissingIdsRemainRemovableAndSelectionDoesNotChange() {
        val old=WorkLabel(1,"旧名称","#285A59",false)
        val current=WorkLabel(1,"新名称","#F3CCA8")
        val result=resolveSelectedLabels(listOf(current),listOf(old),listOf(1,9))
        assertEquals(current,result.first())
        assertEquals(9L,result.last().id)
        assertFalse(result.last().active)
        assertEquals(listOf(1L),toggleLabelSelection(result.map {it.id},9))
    }
}
