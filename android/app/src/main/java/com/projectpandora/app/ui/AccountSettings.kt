package com.projectpandora.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import android.util.Base64
import com.projectpandora.app.R
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel

@Composable fun ProfileAvatar(data: String?) {
    val image=remember(data) {runCatching {data?.substringAfter(',')?.let {Base64.decode(it,Base64.DEFAULT)}?.let {BitmapFactory.decodeByteArray(it,0,it.size)}?.asImageBitmap()}.getOrNull()}
    if(image==null)Icon(Icons.Outlined.Person,"默认头像",modifier=Modifier.size(48.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
    else Image(image,"我的头像",modifier=Modifier.size(48.dp).clip(CircleShape))
}

@Composable fun AccountSettings(state: AppState,model: PandoraViewModel,onAvatar: ()->Unit) {
    var passwordOpen by remember {mutableStateOf(false)}
    val enabled=!state.saving && !state.developmentPreview
    ProfileSection("账号安全") {
        ProfileEntry("更换头像",enabled,onAvatar)
        HorizontalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.08f))
        ProfileEntry("修改密码",enabled) {passwordOpen=true}
        if(state.myProfile?.avatarData!=null) {
            HorizontalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.08f))
            ProfileEntry("移除头像",enabled) {model.changeAvatar(null)}
        }
    }
    ProfileSection("工作入口") {
        Row(Modifier.height(IntrinsicSize.Min)) {
            ProfileShortcut("通知与审核",R.drawable.console_bell,!state.saving,Modifier.weight(1f),state.unreadCount) {model.screen("inbox")}
            VerticalDivider(Modifier.padding(vertical=10.dp),color=MaterialTheme.colorScheme.onSurface.copy(alpha=.08f))
            ProfileShortcut(if(state.session?.role=="FOUNDER")"维护标签" else "品牌标签",R.drawable.business_ticket,!state.saving,Modifier.weight(1f)) {model.screen("labels")}
            VerticalDivider(Modifier.padding(vertical=10.dp),color=MaterialTheme.colorScheme.onSurface.copy(alpha=.08f))
            ProfileShortcut("公司组织",R.drawable.business_visit,!state.saving,Modifier.weight(1f)) {model.screen("organization")}
        }
    }
    if(passwordOpen)PasswordDialog(state,model) {passwordOpen=false}
}

@Composable private fun ProfileShortcut(title: String,icon: Int,enabled: Boolean,modifier: Modifier,unread: Long=0L,onClick: ()->Unit) {
    Surface(onClick=onClick,enabled=enabled,color=androidx.compose.ui.graphics.Color.Transparent,modifier=modifier.fillMaxHeight()) {
        Column(Modifier.heightIn(min=64.dp).padding(top=10.dp,bottom=6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            BadgedBox(badge={if(unread>0)Badge {Text(if(unread>99)"99+" else unread.toString(),style=MaterialTheme.typography.labelSmall)}}) {
                Icon(painterResource(icon),null,tint=MaterialTheme.colorScheme.secondary,modifier=Modifier.size(20.dp))
            }
            Text(title,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurface.copy(alpha=if(enabled)1f else .45f))
        }
    }
}

@Composable private fun PasswordDialog(state: AppState,model: PandoraViewModel,onClose: ()->Unit) {
    // Passwords are deliberately never saved to disk or restored after process death.
    var current by remember {mutableStateOf("")}
    var new by remember {mutableStateOf("")}
    var confirm by remember {mutableStateOf("")}
    val valid=new.length>=8 && new.toByteArray(Charsets.UTF_8).size<=72 && current.isNotEmpty() && new==confirm
    AlertDialog(modifier=Modifier.imePadding().panelOutline(MaterialTheme.shapes.extraLarge),onDismissRequest={if(!state.saving)onClose()},title={Text("修改密码")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("修改成功后，所有设备需要使用新密码重新登录。")
        OutlinedTextField(value=current,onValueChange={current=it},label={Text("当前密码")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!state.saving,colors=inkFieldColors())
        OutlinedTextField(value=new,onValueChange={new=it},label={Text("新密码（至少 8 位）")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!state.saving,colors=inkFieldColors())
        OutlinedTextField(value=confirm,onValueChange={confirm=it},label={Text("确认新密码")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!state.saving,isError=confirm.isNotEmpty() && confirm!=new,colors=inkFieldColors())
        state.profileError?.let {Text(it,color=MaterialTheme.colorScheme.error)}
    }},confirmButton={ControlTextButton(onClick={model.changePassword(current,new)},enabled=valid && !state.saving) {Text(if(state.saving)"保存中…" else "确认修改")}},dismissButton={ControlTextButton(onClick=onClose,enabled=!state.saving) {Text("取消")}})
}
