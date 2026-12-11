package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.projectpandora.app.R
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun PandoraApp(state: AppState, model: PandoraViewModel) {
    if(state.session==null) {
        Surface(Modifier.fillMaxSize()) {
            InkLogin(state,model::login,model::enterDevelopment)
        }
        return
    }
    val feedback=LocalControlFeedback.current
    var companyTab by rememberSaveable(state.session.server,state.session.userId) {mutableStateOf(COMPANY_CALENDAR)}
    val homeHeader=state.editor==null && state.selectedTaskId==null && state.screen in listOf("home","ai")
    var directoryRefresh by remember {mutableStateOf<(() -> Unit)?>(null)}
    var businessRefresh by remember {mutableStateOf<(() -> Unit)?>(null)}
    var syncDetails by remember {mutableStateOf(false)}
    val pageState=rememberSaveableStateHolder()
    var showLogCalendar by rememberSaveable(state.session.server,state.session.userId) {mutableStateOf(false)}
    val readFailures=listOfNotNull(state.panelError?.let {"总览：$it"},state.taskError?.let {"任务：$it"},state.logError?.let {"日志：$it"})
    val retained=state.tasks.isNotEmpty() || state.logs.isNotEmpty() || state.panels!=null
    if(syncDetails)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),onDismissRequest={syncDetails=false},title={Text("同步失败")},text={Text(readFailures.joinToString("\n\n")+if(retained)"\n\n正在显示上次成功读取的内容。" else "\n\n暂时无法读取工作内容。")},confirmButton={ControlTextButton(onClick={syncDetails=false;model.refresh()},enabled=!state.loading) {Text("重试")}},dismissButton={ControlTextButton(onClick={syncDetails=false}) {Text("关闭")}})
    val showFloating=state.editor==null && state.selectedTaskId==null && !state.dispatchOpen && state.screen in listOf("home","ai","logs")
    val headerHeight=(if(homeHeader && (readFailures.isNotEmpty() || state.developmentPreview))96.dp else if(homeHeader)72.dp else if(state.developmentPreview)64.dp else 48.dp) * maxOf(1f,LocalDensity.current.fontScale)
    BackHandler(enabled=state.editor==null && state.selectedTaskId==null && state.screen!="home" && !state.dispatchOpen) {
        if(!state.saving)when {
            state.screen=="crm-service" -> model.screen("notifications")
            state.screen=="logs" && showLogCalendar -> showLogCalendar=false
            state.screen=="day" && companyTab!=COMPANY_CALENDAR -> {
                model.selectDate(today().toString())
                companyTab=COMPANY_CALENDAR
            }
            state.screen=="labels" -> model.screen("profile")
            state.screen in listOf("organization","inbox") -> model.backFromWorkspace()
            state.screen in listOf("tasks","directory","archive") -> model.screen("day")
            else -> model.screen("home")
        }
    }
    val pageTitle=when {
        state.editor!=null -> "工作日志"
        state.screen=="home" || state.screen=="ai" -> "首页"
        state.dispatchOpen -> if(state.dispatchEditor?.taskId==null)"新建任务" else "编辑任务"
        state.screen=="functions" -> "职能"
        state.selectedTaskId!=null -> "任务详情"
        state.screen=="tasks" -> "任务列表"
        state.screen=="directory" -> "通讯录"
        state.screen=="organization" -> AppRoles.scopeLabel(state.session.role)
        state.screen=="logs" -> "工作日志"
        state.screen=="day" -> "公司"
        state.screen=="crm-service" -> "服务详情"
        state.screen=="profile" -> "我的"
        state.screen=="archive" -> "本人档案"
        state.screen=="notifications" -> "消息中心"
        state.screen=="inbox" -> if(AppRoles.canReview(state.session.role))"通知与审核" else "消息通知"
        state.screen=="labels" -> "品牌标签"
        else -> "潘多拉"
    }
    Box(Modifier.fillMaxSize()) {
    WorkspaceBackground(Modifier.matchParentSize())
    Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background))
    Scaffold(containerColor=Color.Transparent,contentColor=MaterialTheme.colorScheme.onBackground,topBar={if(state.screen!="labels" && state.editor==null)Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top=12.dp,bottom=6.dp),contentAlignment=Alignment.TopCenter) {TopAppBar(modifier=Modifier.widthIn(max=600.dp).fillMaxWidth(),expandedHeight=headerHeight,windowInsets=WindowInsets(0,0,0,0),navigationIcon={
        if(state.screen=="inbox" && state.selectedTaskId==null && !state.dispatchOpen) {
            Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                SmallBackButton(onClick=model::backFromWorkspace,enabled=!state.saving)
            }
        } else if(state.screen!="profile")IconButton(onClick={feedback();model.loadNotifications();model.screen("inbox")},enabled=!state.saving,modifier=Modifier.size(48.dp).padding(2.dp).background(MaterialTheme.colorScheme.surface,MaterialTheme.shapes.small)) {
            Box(Modifier.fillMaxSize()) {
                Icon(painterResource(R.drawable.console_bell),contentDescription="消息",modifier=Modifier.align(Alignment.Center).size(21.dp))
                if(state.unreadCount>0)Badge(modifier=Modifier.align(Alignment.TopEnd).padding(end=2.dp,top=2.dp)) {
                    Text(if(state.unreadCount>99)"99+" else state.unreadCount.toString(),maxLines=1)
                }
            }
        }
    },title={Column(Modifier.padding(start=8.dp).inkReadingSurface().semantics {if(homeHeader && readFailures.isNotEmpty())contentDescription="同步失败"}.clickable(enabled=homeHeader && readFailures.isNotEmpty()) {syncDetails=true},verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Text(pageTitle,style=MaterialTheme.typography.headlineSmall,fontFamily=ConsoleDisplay,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
        if(homeHeader)Text("${today().monthValue}月${today().dayOfMonth}日 · ${listOf("周一","周二","周三","周四","周五","周六","周日")[today().dayOfWeek.value-1]}${if(readFailures.isNotEmpty())"" else if(state.developmentPreview)" · 未连接" else if(state.loading)" · 同步中" else " · 已同步"}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,modifier=Modifier.inkReadingSurface())
        if(homeHeader && readFailures.isNotEmpty())Text("同步失败 · ${if(retained)"上次内容" else "查看原因"} ›",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error,maxLines=2)
        if(state.developmentPreview)Text("本地预览",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
    }},actions={
        if(state.screen=="day" && state.selectedTaskId==null && !state.dispatchOpen)Row(Modifier.padding(end=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(companyTab==COMPANY_CALENDAR) {
                listOf("tasks" to "全部任务","directory" to "通讯录").forEach {(destination,label)->
                    BackdropTextButton(onClick={model.screen(destination)},modifier=Modifier.size(width=76.dp,height=40.dp),
                        enabled=!state.saving,contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp)) {
                        Text(label,style=MaterialTheme.typography.labelMedium,maxLines=1)
                    }
                }
            }
            if(companyTab==COMPANY_CRM)WorkspaceHeaderButton("刷新",R.drawable.console_sync,!state.saving && businessRefresh!=null) {
                businessRefresh?.invoke()
            }
        }
        if(!showFloating && !state.dispatchOpen && state.selectedTaskId==null && state.screen in listOf("directory","organization","archive","tasks","inbox"))WorkspaceHeaderButton("刷新",R.drawable.console_sync,!state.saving) {
            when(state.screen) {"directory"->(directoryRefresh ?: model::loadDirectory).invoke();"organization"->model.loadOrganization();"archive"->model.loadProfile();else->model.refresh()}
        }
    },colors=TopAppBarDefaults.topAppBarColors(containerColor=Color.Transparent))}},floatingActionButton={
        if(showFloating)Column(Modifier.padding(end=4.dp,bottom=80.dp),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            FloatingWorkspaceButton("刷新",R.drawable.console_sync,!state.loading && !state.organizationLoading && !state.saving,state.loading || state.organizationLoading) {feedback();if(state.screen=="organization")model.loadOrganization() else model.refresh()}
            FloatingWorkspaceButton("写日志",R.drawable.console_add,!state.saving) {feedback();model.edit()}
        }
    },bottomBar={
        if(state.editor==null && state.selectedTaskId==null && !state.dispatchOpen)Column {
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {NavigationBar(containerColor=MaterialTheme.colorScheme.background,tonalElevation=0.dp,modifier=Modifier.widthIn(max=600.dp).fillMaxWidth().height(72.dp),windowInsets=WindowInsets(0,0,0,0)) {
                val items=listOf(Triple("home","首页",R.drawable.console_home),Triple("day","公司",R.drawable.console_calendar),Triple("logs","日志",R.drawable.console_log),Triple("profile","我的",R.drawable.console_person))
                items.forEach {(key,label,icon)->
                    val active=state.screen==key || (state.screen in listOf("organization","inbox") && state.workspaceReturnScreen==key) || (key=="day" && state.screen in listOf("tasks","directory","archive","crm-service")) || (key=="profile" && state.screen=="labels") || (key=="home" && state.screen=="ai")
                    val filled=when(key) {"home"->Icons.Filled.Home;"day"->Icons.Filled.DateRange;"logs"->Icons.Filled.Edit;else->Icons.Filled.Person}
                    NavigationBarItem(selected=active,onClick={feedback();model.screen(key)},enabled=!state.saving,
                        icon={if(active && key=="day")Icon(painterResource(R.drawable.console_calendar_filled),null,modifier=Modifier.size(21.dp)) else if(active)Icon(filled,null,modifier=Modifier.size(21.dp)) else Icon(painterResource(icon),null,modifier=Modifier.size(21.dp))},
                        label={Text(label,maxLines=1,softWrap=false,style=MaterialTheme.typography.labelSmall)},
                        colors=NavigationBarItemDefaults.colors(indicatorColor=Color.Transparent,selectedIconColor=MaterialTheme.colorScheme.primary,selectedTextColor=MaterialTheme.colorScheme.primary))
                }
            }}
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }) {padding->Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {Column(Modifier.fillMaxHeight().widthIn(max=600.dp).fillMaxWidth().padding(padding)) {
        state.notificationReadError?.let {Box(Modifier.padding(horizontal=20.dp,vertical=8.dp)) {Hint(it,true,onRetry=model::retryNotificationRead,retryEnabled=!state.notificationReadBusy)}}
        state.notice?.takeUnless {state.developmentPreview && it.startsWith("开发预览：")}?.let {Box(Modifier.padding(horizontal=20.dp,vertical=8.dp)) {Hint(it)}}
        AnimatedContent(targetState=state,modifier=Modifier.fillMaxSize(),contentKey={"${it.screen}:${it.editor!=null}:${it.selectedTaskId}:${it.dispatchOpen}:${it.notifiedCrmServiceId}"},transitionSpec={
            val origin=when {
                initialState.screen=="home" && targetState.screen=="tasks"->TransformOrigin(1f,0f)
                initialState.screen=="home" && targetState.screen=="logs"->TransformOrigin(1f,1f)
                else->TransformOrigin(0.5f,0.5f)
            }
            overviewTransition(origin)
        },label="workspace-page-expand") {page->
        if(page.editor!=null)EditorScreen(page,model)
        else if(page.selectedTaskId!=null || page.dispatchOpen)TaskScreen(page,model)
        else when(page.screen) {
            "home" -> HomeScreen(page,model)
            "logs" -> pageState.SaveableStateProvider("logs:${page.session?.server}:${page.session?.userId}") {
                LogsScreen(page,model,allDates=!showLogCalendar,onToggleDates={showLogCalendar=!showLogCalendar})
            }
            "tasks" -> TaskScreen(page,model)
            "day" -> pageState.SaveableStateProvider("company:${page.session?.server}:${page.session?.userId}") {
                CompanyScreen(page,model,companyTab,onTabChange={ next ->
                    if (next == COMPANY_CALENDAR && next != companyTab) model.selectDate(today().toString())
                    companyTab = next
                },onRefreshChanged={businessRefresh=it})
            }
            "crm-service" -> page.notifiedCrmServiceId?.let { id ->
                key(page.session,id) {
                    CompanyBusinessScreen(page,model,initialServiceId=id,onExit={model.screen("notifications")})
                }
            }
            "ai" -> HomeScreen(page,model)
            "profile" -> ProfileScreen(page,model)
            "archive" -> EmployeeArchiveScreen(page,model)
            "inbox" -> InboxScreen(page,model)
            "labels" -> LabelsScreen(page,model)
            "organization" -> OrganizationScreen(page,model)
            "directory" -> pageState.SaveableStateProvider("directory:${page.session?.server}:${page.session?.userId}") {
                DirectoryScreen(page,model,onRefreshChanged={directoryRefresh=it})
            }
        }
        }
    }}}
    }
}

@Composable private fun WorkspaceHeaderButton(label: String,icon: Int,enabled: Boolean,loading: Boolean=false,onClick: ()->Unit) {
    Surface(onClick=onClick,enabled=enabled,color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.secondary,shape=MaterialTheme.shapes.medium,shadowElevation=0.dp,modifier=Modifier.size(48.dp).semantics {contentDescription=label}) {
        Box(contentAlignment=Alignment.Center) {
            if(loading)CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
            else Icon(painterResource(icon),null,modifier=Modifier.size(23.dp))
        }
    }
}

@Composable private fun WorkspaceBackground(modifier: Modifier) {
    val dark=LocalAppearance.current.mode==Appearance.DARK
    // Map the same artwork's ivory, petrol and copper to their night counterparts.
    val nightFilter=remember {ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        0.75f,-0.85f,0f,0f,40.8f,
        -0.20f,0.10f,0f,0f,55.335f,
        -0.20f,0.13f,0f,0f,52.785f,
        0f,0f,0f,1f,0f
    )))}
    Image(painter=painterResource(R.drawable.paper_background_balanced),contentDescription=null,
        modifier=modifier,contentScale=ContentScale.FillBounds,colorFilter=if(dark)nightFilter else null)
}

@Composable private fun FloatingWorkspaceButton(label: String,icon: Int,enabled: Boolean,loading: Boolean=false,onClick: ()->Unit) {
    Surface(onClick=onClick,enabled=enabled,color=MaterialTheme.colorScheme.surface.copy(alpha=0.88f),contentColor=MaterialTheme.colorScheme.secondary,shape=MaterialTheme.shapes.medium,shadowElevation=6.dp,modifier=Modifier.size(48.dp).semantics {contentDescription=label}) {
        Box(contentAlignment=Alignment.Center) {
            if(loading)CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
            else Icon(painterResource(icon),null,modifier=Modifier.size(23.dp))
        }
    }
}

@Composable private fun ProfileScreen(state: AppState,model: PandoraViewModel) {
    val me=state.session ?: return
    val settings=LocalFeedbackSettings.current
    val appearance=LocalAppearance.current
    var leaving by remember {mutableStateOf(false)}
    var details by remember {mutableStateOf<String?>(null)}
    var avatarPicker by remember {mutableStateOf(false)}
    var showProfileDetails by remember {mutableStateOf(false)}
    var editingProfile by remember {mutableStateOf(false)}
    if(editingProfile)state.profile?.let {profile->EditOwnProfile(profile,state,model) {editingProfile=false}}
    val avatars=listOf("🦊","🐼","🐯","🐻","🦉","🐳","🌿","⭐","🔥","🍀")
    val pickImage=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {uri-> if(uri!=null) {model.changeAvatar(uri);avatarPicker=false}}
    val permissionText=when(me.role) {
        "FOUNDER"->"创始人：可给公司任一业务成员建任务、修改任务定义；创建及本人提交进度直接生效，其他成员的进度仍须其当前直属上级审批。"
        "DEPT_HEAD"->"部门老总：可给公司任一业务成员建任务，创建及本人进度须当前直属上级审批；可审核直属下级申请；可穿透查看部门下属；查看直属上级须申请并获批准。"
        "TEAM_LEAD"->"团队长：可给公司任一业务成员建任务，创建及本人进度须当前直属上级审批；可审核直属下级申请；可查看团队下属；查看直属上级须申请并获批准。"
        "LEADER"->"当前连接旧版演示服务，权限以该服务为准。"
        else->"员工：可给公司任一业务成员建任务，创建及本人进度经当前直属上级审批后生效；查看直属上级须申请并获批准。"
    }
    details?.let {section->AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={details=null},title={Text(if(section=="access")"账号与权限" else "当前服务")},text={Text(if(section=="access")"$permissionText\n\n组织关系由管理员在 Web 维护；组织查看与申请从公司页的员工人事进入。" else "${me.server}\n\n工作记录保存在此服务。无法连接时，请检查网络或联系管理员。")},confirmButton={ControlTextButton(onClick={details=null}) {Text("关闭")}})}
    if(avatarPicker)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={avatarPicker=false},title={Text("选择头像")},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        avatars.chunked(5).forEach {row-> Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            row.forEach {emoji-> Surface(shape=androidx.compose.foundation.shape.CircleShape,color=if(state.profile?.avatar==emoji)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.size(48.dp).clickable(enabled=!state.saving){model.changeAvatar(emoji);avatarPicker=false}) {Box(contentAlignment=Alignment.Center){Text(emoji,style=MaterialTheme.typography.titleLarge)}}}
        }}
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        ControlTextButton(onClick={pickImage.launch("image/*")},enabled=!state.saving) {Text("从相册上传图片")}
        Text("可选系统头像，或从相册上传方形照片（会自动压缩）。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }},confirmButton={ControlTextButton(onClick={avatarPicker=false}) {Text("关闭")}})
    if(leaving)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={leaving=false},title={Text(if(state.developmentPreview)"退出开发预览？" else "退出当前账号？")},text={Text(if(state.developmentPreview)"预览没有登录业务账号，也未向服务器提交数据。" else "工作记录已保存在当前服务。未提交输入会保留在这台设备，再次登录原账号可继续。")},confirmButton={ControlTextButton(onClick={leaving=false;model.logout()}) {Text("退出登录")}},dismissButton={ControlTextButton(onClick={leaving=false}) {Text("取消")}})
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(top=8.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        val profile=state.profile
        val avatarImage=remember(state.myProfile?.avatarData,state.profile?.avatarImage){decodeAvatarImage(state.myProfile?.avatarData ?: state.profile?.avatarImage)}
        ProfileSection(null) {
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Surface(shape=androidx.compose.foundation.shape.CircleShape,color=MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.size(56.dp).clickable(enabled=!state.saving && !state.developmentPreview){avatarPicker=true}) {
                Box(contentAlignment=androidx.compose.ui.Alignment.Center,modifier=Modifier.fillMaxSize()) {
                    if(avatarImage!=null) Image(bitmap=avatarImage,contentDescription="头像",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.CircleShape))
                    else Text(profile?.avatar?.takeIf {it.isNotBlank()} ?: (profile?.displayName ?: me.displayName ?: me.username).take(1),style=MaterialTheme.typography.titleLarge)
                }
            }
            Column(verticalArrangement=Arrangement.spacedBy(4.dp),modifier=Modifier.weight(1f)) {
                Text(profile?.displayName ?: me.displayName ?: me.username,style=MaterialTheme.typography.titleMedium)
                Text(AppRoles.label(me.role)+" · "+me.username,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            ControlOutlinedButton(onClick={showProfileDetails=!showProfileDetails},modifier=Modifier.weight(1f).fillMaxHeight(),
                enabled=profile!=null && !state.saving) {Text(if(showProfileDetails)"收起档案" else "本人档案")}
            ControlOutlinedButton(onClick={editingProfile=true},modifier=Modifier.weight(1f).fillMaxHeight(),
                enabled=profile!=null && !state.saving && !state.developmentPreview) {Text("编辑档案")}
        }
        if(state.profileLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
        state.profileError?.let {Hint(it,true,onRetry=model::refresh)}
        if(showProfileDetails)state.profile?.let {profile->
            listOf("姓名" to profile.displayName,"账号手机号" to profile.phone,
                "出生日期" to profile.birthDate,"性别" to profileGenderLabel(profile.gender),"入职日期" to profile.hireDate,
                "紧急联系人" to profileContactName(profile.emergencyContact),"紧急联系电话" to profile.emergencyPhone,"联系地址" to profileAddress(profile.address),
                "直属上级" to (profile.managerName?.takeIf {it.isNotBlank()} ?: if(me.role=="FOUNDER")"无直属上级" else "未设置")).forEach {(label,value)->
                Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.width(100.dp))
                    Text(value?.takeIf {it.isNotBlank()} ?: "未填写",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
                }
            }

        }
        }
        AccountSettings(state,model) {avatarPicker=true}
        ProfileSection("显示与反馈") {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectableGroup(),verticalAlignment=Alignment.CenterVertically) {
            Text("外观",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
            listOf(Appearance.LIGHT to "浅色",Appearance.DARK to "深色").forEach {(mode,label)->
                Row(Modifier.widthIn(min=80.dp).heightIn(min=48.dp).selectable(selected=appearance.mode==mode,role=Role.RadioButton,onClick={appearance.select(mode)}),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    RadioButton(selected=appearance.mode==mode,onClick=null,modifier=Modifier.size(20.dp).scale(0.8f),colors=RadioButtonDefaults.colors(selectedColor=MaterialTheme.colorScheme.secondary,unselectedColor=MaterialTheme.colorScheme.onSurfaceVariant))
                    Text(label,style=MaterialTheme.typography.bodyMedium)
                }
            }
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        FeedbackRow("按键触感",settings.haptic,settings.setHaptic)
        FeedbackRow("按键声音",settings.sound,settings.setSound)
        ProfileEntry("试听声音与触感",settings.sound || settings.haptic) {}
        }
        ProfileSection("服务信息") {
            ProfileEntry("账号与权限",!state.saving) {details="access"}
            ProfileEntry("当前服务",!state.saving) {details="service"}
            Text("版本 ${com.projectpandora.app.BuildConfig.VERSION_NAME}（${com.projectpandora.app.BuildConfig.VERSION_CODE}）",
                color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
        }
        ControlOutlinedButton(onClick={leaving=true},enabled=!state.saving,modifier=Modifier.fillMaxWidth()) {
            Text(if(state.developmentPreview)"退出预览" else "退出登录")
        }
    }
}

@Composable internal fun ProfileSection(title: String?,content: @Composable ColumnScope.()->Unit) {
    Surface(color=MaterialTheme.colorScheme.surface.copy(alpha=.97f),shape=MaterialTheme.shapes.medium,
        modifier=Modifier.fillMaxWidth().panelOutline()) {
        Column(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            title?.let {Text(it,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary,
                modifier=Modifier.padding(bottom=2.dp))}
            content()
        }
    }
}

@Composable internal fun ProfileEntry(title: String,enabled: Boolean,onClick: ()->Unit) {
    ControlTextButton(onClick=onClick,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=44.dp),
        colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.onSurface),contentPadding=PaddingValues(0.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Text(title,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,modifier=Modifier.size(20.dp))
        }
    }
}

@Composable private fun FeedbackRow(title: String,value: Boolean,onChange: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(value=value,role=Role.Switch,onValueChange=onChange),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Text(title,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(checked=value,onCheckedChange=null,colors=SwitchDefaults.colors(checkedTrackColor=MaterialTheme.colorScheme.secondary,checkedThumbColor=MaterialTheme.colorScheme.background),modifier=Modifier.scale(0.75f))
    }
}
