package com.leaf.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.util.Locale
import kotlin.math.roundToInt

private val mist=Color(0xFF637B72)
private val mint=Color(0xFFE4EFE6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayer(s:Session, from:String, speaker:Speaker) {
    val n=s.narration
    val items=remember(s.segments,Player.prefs.gentle) { rows(s.segments,Player.prefs.gentle) }
    val row=items.find { it.key==n.activeKey.ifEmpty { from } } ?: items.firstOrNull() ?: return
    val page=row.chapter
    val lines=remember(items,page) { items.filter { it.chapter==page && it.index>=0 } }
    var seek by remember(page) { mutableStateOf<Float?>(null) }
    val index=lines.indexOfFirst { it.key==row.key }.coerceAtLeast(0)
    val cursor=seek?.roundToInt() ?: index
    val book=page.book.ifEmpty { s.first.book.ifEmpty { "叶读" } }
    var sheet by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { speaker.prepare() }
    fun dismissSheet() { speaker.stopPreview(); sheet="" }
    DisposableEffect(Unit) { onDispose { speaker.stopPreview() } }
    Dialog(onDismissRequest={n.panel=false},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFDCECE0),ivory,ivory)))
            .safeDrawingPadding()) {
            val size=minOf(maxWidth*.56f,maxHeight*.34f,290.dp)
            Column(Modifier.fillMaxWidth().heightIn(min=maxHeight).verticalScroll(rememberScrollState()).padding(horizontal=24.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceEvenly) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton({n.panel=false}) { Text("收起",color=pine) }
                    Text("叶 读  ·  听 书",Modifier.weight(1f),color=pine,textAlign=TextAlign.Center,fontWeight=FontWeight.Medium)
                    TextButton({Player.service?.end();n.panel=false}) { Text("结束",color=pine) }
                }
                Box(Modifier.size(size).shadow(14.dp,RoundedCornerShape(18.dp)).background(Color(0xFFE7F1DA))
                    .clip(RoundedCornerShape(18.dp))) {
                    Landscape(Modifier.matchParentSize())
                    Box(Modifier.fillMaxHeight().width(12.dp).background(pine.copy(alpha=.12f)))
                    Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.SpaceBetween) {
                        Text(book,color=ink,fontSize=25.sp,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,
                            lineHeight=34.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
                        Text("叶读  /  有声阅读",color=pine,fontSize=12.sp)
                    }
                }
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(page.title,Modifier.padding(top=16.dp),fontSize=21.sp,fontWeight=FontWeight.Bold,
                        color=ink,maxLines=2,textAlign=TextAlign.Center,overflow=TextOverflow.Ellipsis)
                    Text(n.message.ifEmpty {
                        when {
                            s.loading && n.playing -> "正在加载后续内容…"
                            else -> speaker.label
                        }
                    },
                        color=mist,fontSize=13.sp,maxLines=2,textAlign=TextAlign.Center,overflow=TextOverflow.Ellipsis)
                }
                Text(lines.getOrNull(cursor)?.text ?: row.text,Modifier.fillMaxWidth().padding(vertical=12.dp),
                    color=pine,fontSize=16.sp,lineHeight=25.sp,textAlign=TextAlign.Center,minLines=2,maxLines=3,overflow=TextOverflow.Ellipsis)
                Column {
                    Slider(value=cursor.toFloat(),onValueChange={seek=it},onValueChangeFinished={
                        lines.getOrNull(cursor)?.let { Player.play(it.key) }; seek=null
                    },valueRange=0f..lines.lastIndex.coerceAtLeast(1).toFloat(),enabled=lines.size>1)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("本页 · 第 "+(cursor+1)+" / "+lines.size+" 段",color=mist,fontSize=12.sp)
                        Text(((cursor+1)*100/lines.size.coerceAtLeast(1)).toString()+"%",color=mist,fontSize=12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceEvenly,
                    verticalAlignment=Alignment.CenterVertically) {
                    Transport("上一段",-1) { Player.service?.move(-1) }
                    Transport(if(n.playing)"暂停" else "播放",0,n.playing) {
                        if(n.playing) Player.service?.pause() else Player.play(row.key)
                    }
                    Transport("下一段",1) { Player.service?.move(1) }
                }
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                    listOf("系统音色" to "系统音色","语速" to String.format(Locale.ROOT,"%.1f×",speaker.rate),
                        "定时关闭" to if(Player.timer>0) Player.timer.toString()+" 分钟" else "定时",
                        "选段" to "选段").forEach { (name,label) ->
                        TextButton({sheet=name}) { Text(label,color=pine) }
                    }
                }
            }
        }
        if(sheet.isNotEmpty()) ModalBottomSheet(onDismissRequest={dismissSheet()},containerColor=ivory,
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).navigationBarsPadding()) {
                Text(sheet,color=ink,fontSize=21.sp,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                when(sheet) {
                    "系统音色" -> VoiceLibrary(speaker)
                    "语速" -> {
                        Text(String.format(Locale.ROOT,"朗读速度  %.1f×",speaker.rate))
                        Slider(speaker.rate,{speaker.rate=it},valueRange=.6f..2f,steps=13,onValueChangeFinished=speaker::saveSettings)
                        Text(String.format(Locale.ROOT,"系统音调  %.1f",speaker.pitch))
                        Slider(speaker.pitch,{speaker.pitch=it},valueRange=.7f..1.3f,steps=5,onValueChangeFinished=speaker::saveSettings)
                        Text("从下一句开始生效",color=mist,modifier=Modifier.padding(bottom=24.dp))
                    }
                    "定时关闭" -> listOf(0,10,20,30,45,60,90).forEach { m ->
                        TextButton({Player.service?.schedule(m);dismissSheet()},Modifier.fillMaxWidth()) {
                            Text((if(Player.timer==m)"✓  " else "")+if(m==0)"不定时" else "$m 分钟")
                        }
                    }
                    "选段" -> LazyColumn(Modifier.heightIn(max=480.dp),state=rememberLazyListState(index)) {
                        itemsIndexed(lines) { i,r ->
                            Text((i+1).toString()+"   "+r.text,color=if(i==index) pine else mist,
                                maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.fillMaxWidth().clickable {
                                    Player.play(r.key);dismissSheet()
                                }.padding(vertical=14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Transport(label:String,direction:Int,pausedIcon:Boolean=false,action:()->Unit) {
    val center=direction==0
    val tint=if(center) Color.White else pine
    Surface(onClick=action,color=if(center) pine else mint,shape=CircleShape,
        modifier=Modifier.size(if(center) 76.dp else 52.dp).semantics { contentDescription=label }) {
        Canvas(Modifier.fillMaxSize()) {
            val u=size.width
            if(pausedIcon) {
                for (x in listOf(.34f,.55f)) drawRoundRect(tint,Offset(x*u,.32f*u),Size(.11f*u,.36f*u),CornerRadius(3f))
            } else {
                val x=if(direction<0) .65f else .39f
                val tip=if(direction<0) .33f else .68f
                drawPath(Path().apply { moveTo(x*u,.30f*u); lineTo(tip*u,.5f*u);lineTo(x*u,.70f*u);close() },tint)
                if(!center) drawRect(tint,Offset((if(direction<0).27f else .68f)*u,.30f*u),Size(.055f*u,.40f*u))
            }
        }
    }
}

@Composable
private fun VoiceLibrary(speaker:Speaker) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("当前 · "+speaker.label,Modifier.weight(1f),color=pine,maxLines=1,overflow=TextOverflow.Ellipsis)
        TextButton({speaker.audition()}) { Text("试听") }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=450.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            Text(speaker.status,color=mist)
            if(speaker.engines.size>1) speaker.engines.forEach { engine ->
                TextButton({Player.service?.pause(); speaker.chooseEngine(engine.name)}) {Text(engine.label)}
            }
            Row {
                TextButton({Player.service?.pause();speaker.launchSettings(true)}) { Text("安装系统语音") }
                TextButton({Player.service?.pause();speaker.launchSettings(false)}) { Text("系统设置") }
            }
            Text("仅使用 Android 系统语音。联网音色可能将正文发给系统语音服务商。",fontSize=12.sp,color=mist)
        }
        items(speaker.voices,key={it.name}) { voice ->
            VoiceRow(voice.name+if(voice.isNetworkConnectionRequired)" · 联网" else " · 本机",
                voice.name==speaker.selected) { speaker.stopPreview(); speaker.chooseVoice(voice) }
        }
    }
}

@Composable
private fun VoiceRow(label:String,chosen:Boolean,action:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=action).padding(vertical=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        RadioButton(chosen,action)
        Text(label,color=if(chosen) pine else ink)
    }
}
