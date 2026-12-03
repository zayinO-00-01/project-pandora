package com.projectpandora.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceReturnTest {
    @Test fun personalShortcutsRetainTheirOriginAcrossRelatedPages() {
        assertEquals("profile",workspaceReturnScreen("profile","inbox","day"))
        assertEquals("profile",workspaceReturnScreen("profile","organization","day"))
        assertEquals("profile",workspaceReturnScreen("inbox","organization","profile"))
    }
    @Test fun homeAndLogBellKeepTheirTabThroughNotificationOrganizationLinks() {
        for(origin in listOf("home","logs")) {
            assertEquals(origin,workspaceReturnScreen(origin,"inbox","day"))
            assertEquals(origin,workspaceReturnScreen("inbox","organization",origin))
            assertEquals("day",workspaceReturnScreen("organization","tasks",origin))
        }
        assertEquals("day",workspaceReturnScreen("inbox","organization","unexpected"))
    }
    @Test fun companyEntryAndTaskDetailKeepCompanyReturnAndLeavingClearsPersonalOrigin() {
        assertEquals("day",workspaceReturnScreen("day","inbox","profile"))
        assertEquals("day",workspaceReturnScreen("day","organization","day"))
        assertEquals("day",workspaceReturnScreen("inbox","tasks","profile"))
        assertEquals("day",workspaceReturnScreen("organization","profile","profile"))
        assertEquals("day",workspaceReturnScreen("tasks","inbox","day"))
    }
}
