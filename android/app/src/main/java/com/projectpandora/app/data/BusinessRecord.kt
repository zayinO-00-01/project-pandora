package com.projectpandora.app.data

data class BusinessRecord(val id: Long,val ownerId: Long,val kind: String,val title: String,val subtitle: String,val detail: String,val activityDate: String?=null,val status: String="pending",val revision: Long=0)
data class BusinessRecordInput(val requestId: String,val kind: String,val title: String,val subtitle: String="",val detail: String="",val activityDate: String?=null)
