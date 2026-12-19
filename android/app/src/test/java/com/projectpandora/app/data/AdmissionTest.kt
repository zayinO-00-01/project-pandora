package com.projectpandora.app.data

import org.junit.Assert.*
import org.junit.Test

class AdmissionTest {
    @Test fun showCardMustMatchVenueAndPeriod() {
        val row = CrmService(1,2,"林",CrmMember(3,"王"),"SHOW","COMPLETED",
            "2026-12-18T18:00","2026-12-18T19:00","剧场",emptyList(),"",true,false,false,cardType="THEATRE")
        val card = CrmOrder(4,"shop","001","ANNUAL_CARD","PAID","2026-01-01",
            "2027-01-01",1,true,false,emptyList(),benefit="剧场年卡")
        assertTrue(card.matches(row,3))
        assertFalse(card.matches(row.copy(cardType="MUSIC"),3))
        assertFalse(card.copy(expiresOn="2026-12-18").matches(row,3))
        assertTrue(card.copy(benefit="音乐年卡").matches(row.copy(cardType="MUSIC"),3))
    }
}
