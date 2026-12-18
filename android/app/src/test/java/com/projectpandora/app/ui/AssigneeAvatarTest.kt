package com.projectpandora.app.ui

import com.projectpandora.app.AppState
import com.projectpandora.app.data.*
import org.junit.Assert.*
import org.junit.Test

class AssigneeAvatarTest {
    @Test fun directoryPhotoBelongsToSelectedPersonAndDoesNotLeakToOthers() {
        val person=UserSummary(3,"staff","员工","STAFF")
        val contact=DirectoryContact(3,"staff","员工","STAFF",null,null,null,null,"photo3")
        val state=AppState(directory=listOf(contact))
        assertEquals("photo3",assigneeAvatarContact(person,state).avatarData)
        assertNull(assigneeAvatarContact(person.copy(id=4),state).avatarData)
    }
    @Test fun selfUsesStoredProfilePhotoAndMissingAvatarsKeepNameFallback() {
        val person=UserSummary(3,"staff","员工","STAFF")
        val state=AppState(myProfile=MyProfile(3,"staff","员工","STAFF","own-photo"))
        assertEquals("own-photo",assigneeAvatarContact(person,state).avatarData)
        assertEquals("员工",assigneeAvatarContact(person,AppState()).displayName)
        assertNull(assigneeAvatarContact(person.copy(id=4),state).avatarData)
    }
}
