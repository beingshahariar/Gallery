package com.beingshahariar.gallery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CollectionSheet(title:String,onDismiss:()->Unit,content:@Composable ColumnScope.((()->Unit)->Unit)->Unit){
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val scope=rememberCoroutineScope()
    var closing by remember{mutableStateOf(false)}
    fun finish(action:()->Unit){if(!closing){closing=true;scope.launch{state.hide();action()}}}
    ModalBottomSheet(onDismissRequest={if(!closing)onDismiss()},sheetState=state,shape=MaterialTheme.shapes.extraLarge,containerColor=MaterialTheme.colorScheme.surfaceContainerHigh){
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(title,style=MaterialTheme.typography.headlineSmall)
            content{action->finish(action)}
            TextButton({finish(onDismiss)},modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Cancel")}
        }
    }
}
@Composable internal fun CollectionRenameSheet(name:String,onName:(String)->Unit,onDismiss:()->Unit,valid:Boolean,onConfirm:()->Unit){
    CollectionSheet("Rename collection",onDismiss){finish->
        OutlinedTextField(name,onName,modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Name")})
        Button({finish(onConfirm)},enabled=valid,modifier=Modifier.fillMaxWidth()){Text("Rename")}
    }
}
@Composable internal fun CollectionCoverSheet(media:List<MediaItem>,onDismiss:()->Unit,onChoose:(MediaItem)->Unit){
    CollectionSheet("Change cover",onDismiss){finish->
        if(media.isEmpty())Text("No media available")
        else LazyVerticalGrid(columns=GridCells.Fixed(3),modifier=Modifier.heightIn(max=330.dp),verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            items(media,key={it.key}){item->Card(onClick={finish{onChoose(item)}}){MediaThumbnail(item,Modifier.fillMaxWidth().aspectRatio(1f))}}
        }
    }
}
@Composable internal fun CollectionDetailsSheet(name:String,media:List<MediaItem>,path:String?,onDismiss:()->Unit){
    CollectionSheet("Details",onDismiss){_->
        Text(name,style=MaterialTheme.typography.titleLarge)
        Text("Photos: "+media.count{!it.video&&!it.screenshot})
        Text("Videos: "+media.count{it.video})
        Text("Screenshots: "+media.count{it.screenshot})
        Text("Total: "+media.size+" items")
        Text("Size: "+android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current,media.sumOf{it.bytes.coerceAtLeast(0L)}))
        if(path!=null)Text("Folder: "+path)
    }
}
@Composable internal fun CollectionMoveSheet(batch:List<MediaItem>,media:List<MediaItem>,onDismiss:()->Unit,onMove:(MediaItem)->Unit){
    val volume=batch.firstOrNull()?.uri?.pathSegments?.firstOrNull()
    val candidates=remember(batch,media){media.distinctBy{it.folderKey}.filter{dest->batch.isNotEmpty()&&batch.all{it.uri.pathSegments.firstOrNull()==dest.uri.pathSegments.firstOrNull()}&&batch.any{it.folderKey!=dest.folderKey}}.sortedBy{it.folderPath.lowercase()}}
    var selected by remember{mutableStateOf<MediaItem?>(null)}
    CollectionSheet("Move to another folder",onDismiss){finish->
        Text("Move "+batch.size+" media items. Android may require permission; unsupported moves leave originals in place.")
        if(candidates.isEmpty())Text("No other accessible folder on the same storage volume.")
        Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState())){
            candidates.forEach{item->Row(Modifier.fillMaxWidth().galleryClickable{selected=item},verticalAlignment=Alignment.CenterVertically){RadioButton(selected?.folderKey==item.folderKey,{selected=item});Text(item.folderPath)}}
        }
        Button({selected?.let{dest->finish{onMove(dest)}}},enabled=selected!=null,modifier=Modifier.fillMaxWidth()){Text("Move")}
    }
}
