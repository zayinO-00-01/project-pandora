package com.projectpandora.app.data

data class BusinessRecord(val id: Long,val ownerId: Long,val kind: String,val title: String,val subtitle: String,val detail: String,val activityDate: String?=null,val status: String="pending",val revision: Long=0,val ownerName: String?=null,val participantIds: List<Long> = emptyList(),val participants: List<BusinessParticipant> = emptyList())
data class BusinessRecordInput(val requestId: String,val kind: String,val title: String,val subtitle: String="",val detail: String="",val activityDate: String?=null,val participantIds: Set<Long> = emptySet())

data class BusinessParticipant(val id: Long,val name: String)
