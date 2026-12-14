package com.beingshahariar.gallery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import coil.request.ImageRequest
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class GalleryLayout(val title:String,val columns:Int){
    List("List",1), Grid("Grid",3), Cards("Cards",2), Compact("Compact grid",4);
    companion object { fun parse(value:String?)=entries.firstOrNull{it.name==value}?:Grid }
}
internal data class CollectionTile(val key:String,val title:String,val count:Int,val cover:MediaItem?,val route:String)
internal fun dayOf(item:MediaItem,zone:ZoneId=ZoneId.systemDefault()):LocalDate? =
    if(item.date<=0)null else Instant.ofEpochSecond(item.date).atZone(zone).toLocalDate()
internal fun dateTitle(day:LocalDate?):String{
    val today=LocalDate.now()
    return when(day){null->"Unknown date";today->"Today";today.minusDays(1)->"Yesterday";else->day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy",Locale.getDefault()))}
}
internal fun durationLabel(ms:Long):String{
    if(ms<=0)return "Expired"
    val seconds=ms/1000+if(ms%1000L!=0L)1 else 0
    return when{seconds<60->"$seconds sec left";seconds<3600->((seconds+59)/60).toString()+" min left";seconds<86400->((seconds+3599)/3600).toString()+" hr left";seconds<31536000->((seconds+86399)/86400).toString()+" days left";else->(seconds/31536000).toString()+" yr "+((seconds%31536000)/86400).toString()+" d left"}
}
@Composable internal fun LayoutPicker(layout:GalleryLayout,onChange:(GalleryLayout)->Unit,onDefault:(()->Unit)?=null){
    var expanded by remember{mutableStateOf(false)}
    Box{
        IconButton({expanded=true}){Icon(layoutIcon(layout),"Layout: "+layout.title)}
        DropdownMenu(expanded,{expanded=false}){
            if(onDefault!=null)DropdownMenuItem(text={Text("Use default layout")},onClick={onDefault();expanded=false})
            GalleryLayout.entries.forEach{mode->
                DropdownMenuItem(text={Text(mode.title)},leadingIcon={Icon(layoutIcon(mode),null)},trailingIcon={if(mode==layout)Icon(Icons.Default.Check,"Selected")},onClick={onChange(mode);expanded=false})
            }
        }
    }
}
private fun layoutIcon(layout:GalleryLayout)=when(layout){GalleryLayout.List->Icons.Default.ViewList;GalleryLayout.Grid->Icons.Default.GridView;GalleryLayout.Cards->Icons.Default.ViewAgenda;GalleryLayout.Compact->Icons.Default.Apps}
@Composable internal fun CollectionSection(title:String,layout:GalleryLayout,tiles:List<CollectionTile>,modifier:Modifier=Modifier,leading:@Composable ()->Unit={},footer:@Composable ()->Unit={},onAction:((CollectionTile,String)->Unit)?=null,onOpen:(CollectionTile)->Unit){
    LazyColumn(modifier=modifier.fillMaxWidth(),contentPadding=PaddingValues(bottom=12.dp)){
    item(key="leading"){leading()}
    item(key="section-title"){Row(Modifier.fillMaxWidth().padding(top=6.dp),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
    }}
    if(layout==GalleryLayout.List){
        items(tiles,key={it.key}){tile->
            ListItem(headlineContent={Text(tile.title,maxLines=1,overflow=TextOverflow.Ellipsis)},supportingContent={Text(tile.count.toString()+" items")},leadingContent={
                Surface(shape=MaterialTheme.shapes.medium,modifier=Modifier.size(58.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                    if(tile.cover!=null)MediaThumbnail(tile.cover,Modifier.fillMaxSize())else Box(contentAlignment=Alignment.Center){Icon(Icons.Default.Folder,null)}
                }
            },trailingContent={if(onAction!=null)CollectionOverflow(allowRename=tile.key.startsWith("custom:")||tile.key.startsWith("smart:")||tile.key.startsWith("tag:")){action->onAction(tile,action)}},modifier=Modifier.galleryClickable{onOpen(tile)})
        }
    }else items(tiles.chunked(layout.columns),key={group->"row:"+group.first().key}){group->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            group.forEach{tile->key(tile.key){
                val interaction=remember{MutableInteractionSource()}
                Card(onClick={onOpen(tile)},modifier=Modifier.weight(1f).padding(vertical=4.dp).galleryPress(interaction),interactionSource=interaction,shape=MaterialTheme.shapes.large,colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh)){
                    Box(Modifier.fillMaxWidth().aspectRatio(if(layout==GalleryLayout.Cards)1.4f else 1f),contentAlignment=Alignment.Center){
                        if(tile.cover!=null)MediaThumbnail(tile.cover,Modifier.fillMaxSize())else Icon(Icons.Default.Folder,null,Modifier.size(32.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(start=7.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f).padding(vertical=6.dp)){Text(tile.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium);Text(tile.count.toString(),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                        if(onAction!=null)CollectionOverflow(allowRename=tile.key.startsWith("custom:")||tile.key.startsWith("smart:")||tile.key.startsWith("tag:")){action->onAction(tile,action)}
                    }
                }
            }}
            repeat(layout.columns-group.size){Spacer(Modifier.weight(1f))}
        }
    }
    item(key="footer"){footer()}
    }
}
@Composable internal fun MediaThumbnail(item:MediaItem,modifier:Modifier=Modifier){
    if(item.video){
        val context=androidx.compose.ui.platform.LocalContext.current
        var bitmap by remember(item.uri,item.modified,item.bytes){mutableStateOf<android.graphics.Bitmap?>(null)}
        LaunchedEffect(item.uri,item.modified,item.bytes){
            bitmap=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                runCatching{context.contentResolver.loadThumbnail(item.uri,android.util.Size(240,240),null)}.getOrNull()
            }
        }
        if(bitmap!=null)AsyncImage(bitmap,item.name,modifier,contentScale=ContentScale.Crop)
        else Box(modifier,contentAlignment=Alignment.Center){Icon(Icons.Default.PlayCircle,null)}
    }else {
        val context=androidx.compose.ui.platform.LocalContext.current
        val request=remember(item.uri,item.modified,item.bytes){ImageRequest.Builder(context).data(item.uri).memoryCacheKey(item.key+":"+item.modified+":"+item.bytes).build()}
        AsyncImage(request,item.name,modifier,contentScale=ContentScale.Crop)
    }
}

@Composable internal fun CollectionOverflow(allowRename:Boolean=false,onAction:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Box{
        IconButton({expanded=true},modifier=Modifier.size(40.dp)){Icon(Icons.Default.MoreVert,"Collection options",Modifier.size(20.dp))}
        DropdownMenu(expanded,{expanded=false}){
            val entries= listOf(Triple("select","Select all",Icons.Default.SelectAll),Triple("rename","Rename",Icons.Default.Edit),Triple("cover","Change cover",Icons.Default.Image),Triple("details","Details",Icons.Default.Info),Triple("move","Move to another folder",Icons.Default.DriveFileMove),Triple("trash","Move to Trash",Icons.Default.DeleteOutline))
            entries.filter{it.first!="rename"||allowRename}.forEach{(action,label,icon)->DropdownMenuItem(text={Text(label)},leadingIcon={Icon(icon,null)},onClick={expanded=false;onAction(action)})}
        }
    }
}
/** Shared accent header: count belongs to the title, actions occupy the right edge. */
@Composable internal fun MediaSummaryHeader(title:String,count:Int,layout:GalleryLayout,onLayout:(GalleryLayout)->Unit,onSearch:()->Unit,onTrash:()->Unit,onOpen:(()->Unit)?=null,onDefaultLayout:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().padding(start=12.dp,end=2.dp,top=3.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically){
        val glyph=when(title){"Albums"->Icons.Default.Folder;"SnapKit"->Icons.Default.DocumentScanner;else->Icons.Default.PhotoLibrary}
        Row(Modifier.weight(1f).then(if(onOpen!=null)Modifier.galleryClickable(onOpen) else Modifier).padding(end=2.dp,top=4.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Icon(glyph,null,Modifier.size(23.dp))
            val labelStyle=MaterialTheme.typography.labelSmall
            Text(buildAnnotatedString{
                append(title)
                append(" · ")
                withStyle(SpanStyle(fontSize=labelStyle.fontSize,fontWeight=labelStyle.fontWeight)){append(count.toString()+" items")}
            },style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        IconButton(onSearch){Icon(Icons.Default.Search,"Search")}
        IconButton(onTrash){Icon(Icons.Default.DeleteOutline,"Trash")}
        LayoutPicker(layout,onLayout,onDefaultLayout)
    }
}
@Composable internal fun PhotosSummary(media:List<MediaItem>,layout:GalleryLayout,onLayout:(GalleryLayout)->Unit,onSearch:()->Unit,onTrash:()->Unit,onDefaultLayout:()->Unit){
    val counts=remember(media){listOf(media.count{!it.video&&!it.screenshot},media.count{it.video},media.count{it.screenshot})}
    Surface(color=galleryTileColor(),contentColor=galleryTileContentColor(),shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)){
        Column{
            MediaSummaryHeader("All Media",media.size,layout,onLayout,onSearch,onTrash,onDefaultLayout=onDefaultLayout)
            Row(Modifier.fillMaxWidth().padding(start=16.dp,end=12.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                listOf("Photos","Videos","Screenshots").forEachIndexed{i,label->Text(counts[i].toString()+" "+label,modifier=Modifier.weight(if(i==2)1.3f else 1f),style=MaterialTheme.typography.labelLarge,maxLines=2)}
            }
        }
    }
}
