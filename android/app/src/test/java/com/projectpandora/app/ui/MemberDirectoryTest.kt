package com.projectpandora.app.ui

import com.projectpandora.app.data.CrmCustomer
import org.junit.Assert.assertEquals
import org.junit.Test

class MemberDirectoryTest {
    private fun company(id:Long,parent:Long?=null)=CrmCustomer(id,"COMPANY","企业$id","","",true,parentId=parent)

    @Test fun childrenFollowParentsAndFilteredRootsRemainVisible() {
        val rows=listOf(company(2,1),company(3,1),company(1),company(4,99))
        assertEquals(listOf(1L to 0,2L to 1,3L to 1,4L to 0),companyTree(rows).map{it.first.id to it.second})
    }
    @Test fun cyclicInputDoesNotDuplicateMembers() {
        assertEquals(2,companyTree(listOf(company(1,2),company(2,1))).size)
    }
}
