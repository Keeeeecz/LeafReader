package com.leaf.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
fun Home(history:List<Progress>, shelf:List<Progress>, onShelf:(Progress)->Unit,
         showShelf:Boolean, selectShelf:(Boolean)->Unit,
         open:(String)->Unit, resume:(Progress)->Unit, delete:(Progress)->Unit,
         clear:()->Unit, cookies:()->Unit) {
    var url by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val first = history.firstOrNull()
    val entries = if (showShelf) shelf else history
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
        contentPadding=PaddingValues(horizontal=22.dp,vertical=18.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Canvas(Modifier.size(32.dp)) {
                    val w=size.width
                    drawPath(Path().apply {
                        moveTo(0f,w*.2f); quadraticTo(w*.36f,w*.19f,w*.44f,w*.43f)
                        lineTo(w*.44f,w*.96f); quadraticTo(w*.31f,w*.8f,0f,w*.8f);close()
                    },pine)
                    drawPath(Path().apply {
                        moveTo(w*.54f,w*.96f); lineTo(w*.54f,w*.42f)
                        quadraticTo(w*.59f,w*.12f,w,0f); lineTo(w,w*.51f)
                        quadraticTo(w,w*.84f,w*.54f,w*.96f);close()
                    },Color(0xFF76A475))
                }
                Text("叶读",Modifier.padding(start=10.dp).weight(1f),fontSize=24.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
                Box {
                    TextButton({menu=true}) { Text("更多  ···") }
                    DropdownMenu(menu,{menu=false}) {
                        DropdownMenuItem({Text("打开示例小说")},{menu=false;open("https://demo.invalid/leaf/1")})
                        DropdownMenuItem({Text("清空阅读记录")},{menu=false;confirm="清空阅读记录"})
                        DropdownMenuItem({Text("清除网站数据")},{menu=false;confirm="清除网站数据"})
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Text("从网页开始阅读",fontSize=22.sp,fontWeight=FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(url,{url=it},Modifier.fillMaxWidth(),singleLine=true,
                shape=RoundedCornerShape(18.dp),placeholder={ Text("输入或粘贴章节网址",fontSize=15.sp) },
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri,imeAction=ImeAction.Go),
                keyboardActions=KeyboardActions(onGo={ if (url.isNotBlank()) open(url) }),
                trailingIcon={ Button({open(url)},enabled=url.isNotBlank(),modifier=Modifier.padding(end=8.dp),
                    contentPadding=PaddingValues(horizontal=16.dp)) { Text("打开") } })
            Text("也可以从其他浏览器分享链接到叶读",fontSize=13.sp,color=ink.copy(alpha=.62f),
                modifier=Modifier.padding(top=10.dp,bottom=28.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFFE1EDDE))
                .clickable { if (first == null) open("https://demo.invalid/leaf/1") else resume(first) }) {
                Landscape(Modifier.matchParentSize())
                Column(Modifier.padding(22.dp).fillMaxWidth(.81f)) {
                    Text(if (first==null) "离线示例   /   短篇" else "接着读",color=pine,fontSize=13.sp)
                    Text(first?.name ?: "渡口来信",Modifier.padding(top=12.dp),fontSize=25.sp,
                        fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(first?.title ?: "试试纯净阅读与自动接章",fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Spacer(Modifier.height(24.dp))
                    Text(if (first==null) "阅读示例    →" else "继续阅读    →",color=pine,fontWeight=FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top=24.dp,bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("最近阅读","我的书架 · "+shelf.size).forEachIndexed { i,label ->
                    val selected = showShelf == (i == 1)
                    Surface(onClick={ selectShelf(i == 1) },modifier=Modifier.weight(1f).height(48.dp),
                        color=if (selected) pine else Color(0xFFE7EEE4),shape=RoundedCornerShape(15.dp)) {
                        Box(contentAlignment=Alignment.Center) {
                            Text(label,color=if (selected) Color.White else pine,fontWeight=FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (entries.isEmpty()) Text(if (showShelf) "在阅读菜单或最近阅读中点「加入书架」，就能在这里继续读。"
                else "进入纯净阅读后，进度会保存在本机。",color=ink.copy(alpha=.62f),fontSize=14.sp)
        }
        items(entries,key={it.id}) { p ->
            Row(Modifier.fillMaxWidth().clickable {resume(p)}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(40.dp,54.dp).background(Color(0xFFDDE7D6),RoundedCornerShape(5.dp)),contentAlignment=Alignment.Center) {
                    Text(p.name.take(1),fontFamily=FontFamily.Serif,color=pine,fontSize=21.sp)
                }
                Column(Modifier.padding(horizontal=12.dp).weight(1f)) {
                    Text(p.name,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(p.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                    Text(p.url.substringAfter("://").substringBefore("/"),color=ink.copy(alpha=.62f),fontSize=12.sp)
                }
                var actions by remember(p.id) { mutableStateOf(false) }
                val saved = shelf.any { it.id == p.id }
                Box {
                    TextButton({ actions=true }) { Text(if (saved) "已收藏 ···" else "···") }
                    DropdownMenu(actions,{ actions=false }) {
                        DropdownMenuItem({ Text(if (saved) "移出书架" else "加入书架") },
                            { actions=false; onShelf(p) })
                        if (!showShelf) DropdownMenuItem({ Text("移除阅读记录") },{ actions=false; delete(p) })
                    }
                }
            }
            HorizontalDivider(color=ink.copy(alpha=.08f))
        }
    }
    if (confirm.isNotEmpty()) AlertDialog(onDismissRequest={confirm=""},title={ Text(confirm) },
        text={ Text(if (confirm=="清除网站数据") "将清除缓存和 Cookie，并退出网站登录。" else "最近阅读将被清空，书架和收藏进度不受影响。") },
        confirmButton={ TextButton({ if (confirm=="清除网站数据") cookies() else clear(); confirm="" }) { Text("确认") } },
        dismissButton={ TextButton({confirm=""}) {Text("取消")} })
}

@Composable
fun Landscape(modifier:Modifier) {
    Canvas(modifier) {
        val w=size.width; val h=size.height
        drawCircle(Color(0xFFF2B57E),h*.108f,Offset(w*.82f,h*.29f))
        fun ridge(x:Float,y:Float,tint:Long) {
            drawPath(Path().apply {
                moveTo(w*x,h); cubicTo(w*(x+.16f),h*.91f,w*.78f,h*y,w*.89f,h*(y+.12f))
                lineTo(w,h*(y-.08f)); lineTo(w,h); close()
            },Color(tint))
        }
        ridge(.22f,.45f,0xFFC0D7BE)
        ridge(.4f,.59f,0xFF91B89E)
        ridge(.57f,.72f,0xFF578D78)
        ridge(.68f,.88f,0xFF266455)
    }
}
