package com.sansim.app.ui.ios

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import com.sansim.app.LocalIsDark

object IOS {
    val bg:Color @Composable get() = MaterialTheme.colorScheme.background
    val panel:Color @Composable get() = MaterialTheme.colorScheme.surface
    val fill:Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val label:Color @Composable get() = MaterialTheme.colorScheme.onSurface
    val sub:Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val line:Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val blue:Color @Composable get() = MaterialTheme.colorScheme.primary
    val red:Color @Composable get() = MaterialTheme.colorScheme.error
    val green:Color @Composable get() = MaterialTheme.colorScheme.tertiary
    val group = RoundedCornerShape(14.dp)
    val control = RoundedCornerShape(12.dp)
}

@Composable fun IOSTheme(dark:Boolean, content:@Composable ()->Unit) {
    val colors = if (dark) darkColorScheme(
        background=Color.Black, surface=Color(0xFF1C1C1E), surfaceVariant=Color(0xFF2C2C2E),
        onBackground=Color.White, onSurface=Color.White, onSurfaceVariant=Color(0xFFA9A9AF),
        primary=Color(0xFF0A84FF), onPrimary=Color.White, secondary=Color(0xFF64A9FF),
        tertiary=Color(0xFF30D158), error=Color(0xFFFF453A), outlineVariant=Color(0xFF38383A)
    ) else lightColorScheme(
        background=Color(0xFFF2F2F7), surface=Color.White, surfaceVariant=Color(0xFFF0F0F5),
        onSurface=Color(0xFF111113), onBackground=Color(0xFF111113), onSurfaceVariant=Color(0xFF63636B),
        primary=Color(0xFF006BE6), onPrimary=Color.White, secondary=Color(0xFF006BE6),
        tertiary=Color(0xFF34C759), error=Color(0xFFDC3030), outlineVariant=Color(0xFFDADADF)
    )
    val view = LocalView.current
    val window = (LocalContext.current as? Activity)?.window
    if (window != null && !view.isInEditMode) SideEffect {
        WindowCompat.getInsetsController(window,view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val type = Typography(
        headlineLarge=TextStyle(fontSize=34.sp,lineHeight=40.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.7).sp),
        titleMedium=TextStyle(fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold),
        bodyLarge=TextStyle(fontSize=17.sp,lineHeight=23.sp),
        bodyMedium=TextStyle(fontSize=15.sp,lineHeight=20.sp),
        labelLarge=TextStyle(fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold))
    CompositionLocalProvider(LocalIsDark provides dark, LocalContentColor provides colors.onSurface) {
        MaterialTheme(colorScheme=colors,typography=type,content=content)
    }
}


@Composable fun Glyph(id:Int,size:Int=22,color:Color=IOS.blue,description:String?=null){
    Icon(androidx.compose.ui.res.painterResource(id),description,Modifier.size(size.dp),tint=color)
}
@Composable fun GroupLabel(text:String){
    Text(text,Modifier.padding(start=14.dp,top=9.dp,bottom=7.dp),fontSize=14.sp,lineHeight=19.sp,color=IOS.sub,fontWeight=FontWeight.Medium)
}
@Composable fun GroupRow(id:Int,tint:Color,title:String,note:String="",divider:Boolean=true,enabled:Boolean=true,action:()->Unit){
    val mod=Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=action).heightIn(min=56.dp).padding(horizontal=14.dp)
    Row(mod,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.size(34.dp).background(tint.copy(alpha=.15f),RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){Glyph(id,22,tint)}
        Text(title,Modifier.weight(1f),fontSize=16.sp,color=if(enabled) IOS.label else IOS.sub,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(note.isNotBlank()) Text(note,fontSize=13.sp,color=IOS.sub,maxLines=1,modifier=Modifier.widthIn(max=94.dp),overflow=TextOverflow.Ellipsis)
        Glyph(com.sansim.app.R.drawable.sj_caret_right,14,IOS.sub.copy(alpha=.6f))
    }
    if(divider) HorizontalDivider(Modifier.padding(start=58.dp),thickness=.5.dp,color=IOS.line)
}

@Composable fun IOSHeader(title:String, actions:@Composable RowScope.()->Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start=16.dp,end=12.dp,top=6.dp,bottom=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),color=IOS.label,style=MaterialTheme.typography.headlineLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        actions()
    }
}

@Composable fun IOSSwitch(title:String,checked:Boolean,onChecked:(Boolean)->Unit) {
    val haptic = LocalHapticFeedback.current
    val offset by animateDpAsState(if (checked) 20.dp else 0.dp,spring(stiffness=600f),label="thumb")
    val track by animateColorAsState(if(checked) IOS.green else if(LocalIsDark.current) Color(0xFF414145) else Color(0xFFE2E2E7),tween(170),label="track")
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,role=Role.Switch) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChecked(it)
    }, verticalAlignment=Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end=12.dp),color=IOS.label,style=MaterialTheme.typography.bodyLarge)
        Box(Modifier.size(51.dp,31.dp).background(track,CircleShape).padding(2.dp)) {
            Box(Modifier.offset(x=offset).size(27.dp).shadow(2.dp,CircleShape).background(Color.White,CircleShape))
        }
    }
}

@Composable fun IOSInput(value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,
    label:(@Composable ()->Unit)?=null,singleLine:Boolean=true,minLines:Int=1, hint:String="",search:Boolean=false) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(5.dp)) {
        if(label!=null) CompositionLocalProvider(LocalContentColor provides IOS.sub){
            ProvideTextStyle(MaterialTheme.typography.bodySmall){label()}
        }
        val tint=IOS.sub
        val fieldColor=if(search && com.sansim.app.LocalBackdrop.current != null) IOS.fill.copy(.28f) else IOS.fill
        BasicTextField(value=value,onValueChange=onValueChange,singleLine=singleLine,minLines=if(singleLine) 1 else minLines,
            textStyle=TextStyle(fontSize=if(search) 16.sp else 17.sp,color=IOS.label,lineHeight=22.sp),cursorBrush=SolidColor(IOS.blue),
            modifier=Modifier.fillMaxWidth().background(fieldColor,IOS.control).heightIn(min=if(search) 37.dp else 46.dp).padding(horizontal=12.dp,vertical=if(search) 7.dp else 9.dp),
            decorationBox={ field ->
                Row(verticalAlignment=Alignment.CenterVertically){
                    if(search){
                        Canvas(Modifier.size(17.dp)){
                            drawCircle(tint,size.width*.32f,Offset(size.width*.39f,size.height*.39f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.7.dp.toPx()))
                            drawLine(tint,Offset(size.width*.64f,size.height*.64f),Offset(size.width*.94f,size.height*.94f),1.8.dp.toPx(),StrokeCap.Round)
                        }
                        Spacer(Modifier.width(7.dp))
                    }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart){
                        if(value.isEmpty() && hint.isNotEmpty()) Text(hint,color=tint,fontSize=15.sp,maxLines=if(singleLine) 1 else 3,overflow=TextOverflow.Ellipsis)
                        field()
                    }
                }
            })
    }
}

@Composable fun IOSButton(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    shape:Shape=IOS.control,colors:ButtonColors=ButtonDefaults.buttonColors(containerColor=IOS.blue,contentColor=Color.White),
    contentPadding:PaddingValues=PaddingValues(horizontal=10.dp,vertical=7.dp),content:@Composable RowScope.()->Unit) {
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .974f else 1f,tween(100),label="tap")
    Button(onClick=onClick,enabled=enabled,modifier=modifier.heightIn(min=44.dp).scale(scale),shape=shape,
        colors=colors,interactionSource=source,contentPadding=contentPadding,content=content)
}

@Composable fun IOSSecondaryButton(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    danger:Boolean=false,content:@Composable RowScope.()->Unit) {
    val tint=if(danger) IOS.red else IOS.blue
    IOSButton(onClick,modifier,enabled,colors=ButtonDefaults.buttonColors(containerColor=tint.copy(alpha=.12f),contentColor=tint),content=content)
}

@Composable fun IOSAlert(onDismissRequest:()->Unit,title:@Composable ()->Unit,text:@Composable ()->Unit,
    confirmButton:@Composable ()->Unit,dismissButton:(@Composable ()->Unit)?=null) {
    Dialog(onDismissRequest=onDismissRequest){
        Surface(Modifier.widthIn(max=340.dp).fillMaxWidth(),color=IOS.panel,shape=RoundedCornerShape(22.dp)){
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(20.dp),
                       horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(textAlign=TextAlign.Center)){title()}
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(textAlign=TextAlign.Center)){text()}
                }
                HorizontalDivider(thickness=.5.dp,color=IOS.line)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically){
                    if(dismissButton!=null){
                        Box(Modifier.weight(1f),contentAlignment=Alignment.Center){dismissButton()}
                        VerticalDivider(thickness=.5.dp,color=IOS.line)
                    }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){confirmButton()}
                }
            }
        }
    }
}

@Composable fun IOSSheet(onDismissRequest:()->Unit,content:@Composable ()->Unit){
    Dialog(onDismissRequest,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize().imePadding()) {
            Box(Modifier.matchParentSize().clearAndSetSemantics { }.clickable(interactionSource=remember{MutableInteractionSource()},indication=null,onClick=onDismissRequest))
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(10.dp).widthIn(max=520.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(IOS.panel)){
                Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical=8.dp).size(36.dp,5.dp).background(IOS.line,CircleShape))
                content()
            }
        }
    }
}
