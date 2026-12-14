package com.beingshahariar.gallery

import android.graphics.Bitmap
import android.content.Intent
import android.content.ClipData
import androidx.compose.ui.platform.LocalContext
import android.media.MediaDataSource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import java.time.Instant
import java.time.ZoneId
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.LocalIndication
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class,ExperimentalFoundationApi::class)
@Composable internal fun VaultScreen(
    vault:EncryptedVault,media:List<MediaItem>,onNotice:(String)->Unit,onExport:()->Unit,
    onImport:(List<MediaItem>,Boolean)->Unit,refresh:Int,transferBusy:Boolean,onReauthenticate:()->Unit,layout:GalleryLayout,onLayout:(GalleryLayout)->Unit,onDefaultLayout:()->Unit
){
    var inTrash by remember{mutableStateOf(false)}
    var activeIds by remember(refresh){mutableStateOf(vault.ids())}
    var trashIds by remember(refresh){mutableStateOf(vault.trashIds())}
    val ids=if(inTrash)trashIds else activeIds
    var privateFavorites by remember{mutableStateOf(vault.favoriteIds())}
    var favoritesOnly by remember{mutableStateOf(false)}
    val context=LocalContext.current
    val gridState=rememberLazyGridState()
    var dated by remember{mutableStateOf<List<VaultDatedItem>>(emptyList())}
    var loadingDates by remember{mutableStateOf(true)}
    LaunchedEffect(ids){loadingDates=true;dated=vault.datedItems(ids);loadingDates=false}
    val sections=remember(dated,ids,favoritesOnly,privateFavorites,inTrash){val current=ids.toHashSet();dated.filter{it.id in current&&(inTrash||!favoritesOnly||it.id in privateFavorites)}.groupBy{Instant.ofEpochSecond(it.date).atZone(ZoneId.systemDefault()).toLocalDate()}.toList()}
    var choosing by remember{mutableStateOf(false)}
    var chosen by remember{mutableStateOf<Set<String>>(emptySet())}
    var selecting by remember{mutableStateOf(false)}
    var selectedIds by remember{mutableStateOf<Set<String>>(emptySet())}
    val selectionPadding by animateDpAsState(if(selecting)96.dp else 0.dp,tween(300,easing=GalleryMotion.Ease),label="vaultSelectionPadding")
    var viewing by remember{mutableStateOf("")}
    var action by remember{mutableStateOf("")}
    var target by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val disabled=busy||transferBusy
    BackHandler(enabled=selecting&&!choosing&&viewing.isBlank()&&action.isBlank()){if(!disabled){selecting=false;selectedIds=emptySet()}}
    fun switchTrash(value:Boolean){
        if(!disabled){inTrash=value;selecting=false;selectedIds=emptySet();viewing="";action="";target="";failure=""}
    }
    BackHandler(enabled=inTrash&&!selecting&&!choosing&&viewing.isBlank()&&action.isBlank()){switchTrash(false)}
    fun toggleSelected(id:String){selecting=true;selectedIds=if(id in selectedIds)selectedIds-id else selectedIds+id}
    fun report(e:Exception){failure=e.localizedMessage?:"Could not open private media. Unlock again.";onNotice(failure)}
    fun operate(operation:String){
        if(disabled)return
        val allowed=if(inTrash)setOf("restore","delete") else setOf("return","trash")
        if(operation !in allowed)return
        val currentIds=ids.toSet()
        val batch=if(selecting&&target.isBlank())selectedIds.intersect(currentIds).toList() else listOf(target).filter{it in currentIds}
        action=""
        if(batch.isEmpty())return
        busy=true
        scope.launch{
            var succeeded=0
            var lastError=""
            try{
                for(id in batch){
                    try{
                        when(operation){
                            "return"->{if(vault.returnToGallery(id))succeeded++ else lastError="Public copy saved; private copy retained";onExport()}
                            "trash"->{vault.moveToTrash(id);succeeded++}
                            "restore"->{vault.restoreFromTrash(id);succeeded++}
                            "delete"->{vault.deleteFromTrash(id);succeeded++}
                        }
                    }catch(e:CancellationException){throw e}catch(e:Exception){lastError=e.localizedMessage?:"Operation failed"}
                }
                viewing="";activeIds=vault.ids();trashIds=vault.trashIds()
                privateFavorites=privateFavorites.intersect((activeIds+trashIds).toSet());vault.saveFavoriteIds(privateFavorites)
                selectedIds=selectedIds.intersect((if(inTrash)trashIds else activeIds).toSet());selecting=selectedIds.isNotEmpty()
                failure=lastError
                onNotice((when(operation){"return"->"Returned ";"trash"->"Moved to private Trash: ";"restore"->"Restored ";else->"Deleted "})+succeeded+" / "+batch.size+" private items"+if(lastError.isNotBlank())" · "+lastError else "")
            }finally{busy=false}
        }
    }
    fun toggleFavorite(id:String){privateFavorites=if(id in privateFavorites)privateFavorites-id else privateFavorites+id;vault.saveFavoriteIds(privateFavorites)}
    fun exportSelectedForShare(){
        if(disabled||inTrash)return
        val batch=selectedIds.intersect(activeIds.toSet()).toList()
        action=""
        if(batch.isEmpty())return
        busy=true
        scope.launch{
            val copies=mutableListOf<android.net.Uri>()
            try{
                for(id in batch){
                    copies.add(vault.export(id))
                    onExport()
                }
                shareMedia(context,copies,copies.map{context.contentResolver.getType(it)?:"application/octet-stream"})
                onNotice(copies.size.toString()+" public copies created; originals remain private")
            }catch(e:CancellationException){throw e}catch(e:Exception){report(e);onNotice(copies.size.toString()+" public copies saved before failure; originals remain private")}
            finally{busy=false}
        }
    }
    fun exportForExternal(edit:Boolean){
        if(disabled||inTrash||target !in activeIds)return
        val id=target;action="";busy=true
        scope.launch{
            try{
                val uri=vault.export(id)
                onExport()
                val mime=context.contentResolver.getType(uri)?: "image/*"
                val request=if(edit)Intent(Intent.ACTION_EDIT).setDataAndType(uri,mime) else Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri)
                request.clipData=ClipData.newUri(context.contentResolver,"Gallery copy",uri)
                request.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                onNotice("Public copy created; Vault original remains private")
                context.startActivity(Intent.createChooser(request,if(edit)"Edit public copy" else "Share public copy"))
            }catch(e:CancellationException){throw e}catch(e:Exception){report(e)}finally{busy=false}
        }
    }
    Box(Modifier.fillMaxSize()){
    Column(Modifier.fillMaxSize().padding(horizontal=8.dp)){
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(inTrash){
                IconButton({switchTrash(false)},enabled=!disabled&&!selecting){Icon(Icons.Default.ArrowBack,"Back to Private Vault")}
                Text("Private Trash",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            }else{
                Button({chosen=emptySet();choosing=true},enabled=!disabled&&!selecting,modifier=Modifier.weight(1f)){Icon(Icons.Default.Add,null);Spacer(Modifier.width(6.dp));Text("Add media")}
                LayoutPicker(layout,onLayout,onDefaultLayout)
                IconToggleButton(favoritesOnly,{favoritesOnly=it},enabled=!disabled&&!selecting){Icon(if(favoritesOnly)Icons.Default.Favorite else Icons.Default.FavoriteBorder,"Private favorites")}
                IconButton(onReauthenticate,enabled=!disabled){Icon(Icons.Default.LockOpen,"Unlock again")}
            }
        }
        if(!inTrash)OutlinedButton({switchTrash(true)},enabled=!disabled&&!selecting,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.outlinedButtonColors(containerColor=galleryActionColor(),contentColor=galleryActionContentColor())){Icon(Icons.Default.DeleteOutline,null);Spacer(Modifier.width(8.dp));Text("Trash · "+trashIds.size+" items")}
        else Text("Encrypted · Restore or delete manually",style=MaterialTheme.typography.labelMedium,modifier=Modifier.padding(start=8.dp,end=8.dp,bottom=8.dp))
        if(disabled){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Working…",style=MaterialTheme.typography.labelSmall)}
        if(failure.isNotBlank())Text(failure,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        if(ids.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text(if(inTrash)"Private Trash is empty" else "No private media yet")}
        else if(loadingDates&&sections.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
        else if(sections.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("No private favorites")}
        else LazyVerticalGrid(columns=GridCells.Fixed(layout.columns),state=gridState,modifier=Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),contentPadding=PaddingValues(top=6.dp,bottom=6.dp+selectionPadding)){
            sections.forEach{(day,entries)->
                item(key="day:"+day,span={GridItemSpan(maxLineSpan)}){Text(dateTitle(day),style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(top=10.dp,bottom=4.dp))}
                itemsIndexed(entries,key={_,entry->entry.id}){index,entry->
                    val id=entry.id
                    VaultTile(vault,id,layout=layout,modifier=Modifier.animateItem(fadeInSpec=tween(200,delayMillis=0,easing=GalleryMotion.Ease),placementSpec=MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>(),fadeOutSpec=tween(200,easing=GalleryMotion.Ease)),enabled=!disabled,selected=id in selectedIds,selectionMode=selecting,onLong={toggleSelected(id)},onView={if(selecting)toggleSelected(id)else{viewing=id;failure=""}},onReturn={target=id;action=if(inTrash)"restore" else "return"},onDelete={target=id;action=if(inTrash)"delete" else "trash"},inTrash=inTrash)
                }
            }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter)){
        SelectionActionBar(visible=selecting,count=selectedIds.size,trash=inTrash,privateMode=true,onAll={if(!disabled)selectedIds=sections.flatMap{it.second}.map{it.id}.toSet()},onRestore={if(!disabled){target="";action=if(inTrash)"restore" else "return"}},onDelete={if(!disabled){target="";action=if(inTrash)"delete" else "trash"}},onCancel={if(!disabled){selecting=false;selectedIds=emptySet()}},onShare=if(!inTrash){{if(!disabled){target="";action="shareBatch"}}}else null,mediaActionsEnabled=!disabled&&selectedIds.isNotEmpty())
    }
    }
    if(choosing){
        val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
        var submitting by remember{mutableStateOf(false)}
        fun finish(move:Boolean){if(!submitting&&chosen.isNotEmpty()){submitting=true;val batch=media.filter{it.key in chosen};scope.launch{state.hide();choosing=false;onImport(batch,move)}}}
        ModalBottomSheet(onDismissRequest={if(!submitting)choosing=false},sheetState=state,shape=MaterialTheme.shapes.extraLarge,containerColor=MaterialTheme.colorScheme.surfaceContainerHigh){
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Add photos & videos",style=MaterialTheme.typography.headlineSmall)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(chosen.size.toString()+" selected",Modifier.weight(1f))
                    TextButton({chosen=if(chosen.size==media.size)emptySet()else media.map{it.key}.toSet()},enabled=!submitting){Text("Select all")}
                }
                Text("Videos up to 512 MB",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(media.isEmpty())Text("No accessible media")
                else LazyVerticalGrid(columns=GridCells.Fixed(3),modifier=Modifier.fillMaxWidth().heightIn(min=160.dp,max=330.dp),verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    items(media,key={it.key}){item->
                        val selected=item.key in chosen
                        Card(onClick={chosen=if(selected)chosen-item.key else chosen+item.key},enabled=!submitting){
                            Box(Modifier.fillMaxWidth().aspectRatio(1f)){
                                MediaThumbnail(item,Modifier.fillMaxSize())
                                SelectionBadge(selected,false,Modifier.fillMaxSize())
                                if(item.video)Icon(Icons.Default.PlayCircle,null,Modifier.align(Alignment.BottomStart).padding(4.dp),tint=Color.White)
                            }
                        }
                    }
                }
                Button({finish(true)},enabled=chosen.isNotEmpty()&&!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)){Text("Move to Vault")}
                OutlinedButton({finish(false)},enabled=chosen.isNotEmpty()&&!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text("Copy to Vault")}
                TextButton({if(!submitting){submitting=true;scope.launch{state.hide();choosing=false}}},enabled=!submitting,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Cancel")}
            }
        }
    }
    if(viewing.isNotBlank()){
        val id=viewing
        VaultFullViewer(vault,id,enabled=!disabled,onClose={if(!disabled)viewing=""},onReturn={target=id;action=if(inTrash)"restore" else "return"},onDelete={target=id;action=if(inTrash)"delete" else "trash"},inTrash=inTrash,onUnlock={viewing="";onReauthenticate()},favorite=id in privateFavorites,onFavorite={toggleFavorite(id)},onShare={target=id;action="share"},onEdit={target=id;action="edit"})
    }
    if(action.isNotBlank()){
        val external=action=="share"||action=="edit"
        if(action=="shareBatch"){
            MediaActionSheet(action=MediaSheetAction.Restore,count=selectedIds.intersect(activeIds.toSet()).size,onDismiss={action=""},onConfirm={exportSelectedForShare()},titleOverride="Share public copies?",primaryOverride="Create copies & share",descriptionOverride="Selected files will be copied outside Private Vault before sharing. The encrypted originals remain private. Copies remain public even if sharing is cancelled.")
        }else if(external){
            val edit=action=="edit"
            MediaActionSheet(action=MediaSheetAction.Restore,count=1,onDismiss={action=""},onConfirm={exportForExternal(edit)},titleOverride=if(edit)"Edit public copy?" else "Share public copy?",primaryOverride=if(edit)"Create copy & edit" else "Create copy & share",descriptionOverride="A public copy will be created outside Private Vault. The encrypted original stays in Vault.")
        }else {
            val operation=action
            MediaActionSheet(action=when(operation){"trash"->MediaSheetAction.Trash;"delete"->MediaSheetAction.Delete;else->MediaSheetAction.Restore},count=if(selecting&&target.isBlank())selectedIds.size else 1,onDismiss={action=""},onConfirm={operate(operation)},
                titleOverride=when(operation){"return"->"Return to Gallery?";"trash"->"Move to private Trash?";"restore"->"Restore to Private Vault?";else->"Delete permanently?"},
                primaryOverride=when(operation){"return"->"Return to Gallery";"trash"->"Move to Trash";"restore"->"Restore to Vault";else->"Delete permanently"},
                descriptionOverride=when(operation){"return"->"A verified public copy is created before the encrypted original is removed.";"trash"->"Media stays encrypted in private Trash. Restore or permanently delete it manually.";"restore"->"Media returns to Private Vault and remains encrypted. Nothing becomes public.";else->"Permanently delete the selected private Trash items? This cannot be undone."})
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun VaultTile(vault:EncryptedVault,id:String,layout:GalleryLayout,modifier:Modifier=Modifier,enabled:Boolean,selected:Boolean=false,selectionMode:Boolean=false,onLong:()->Unit={},onView:()->Unit,onReturn:()->Unit,onDelete:()->Unit,inTrash:Boolean=false){
    var thumb by remember(id){mutableStateOf<Bitmap?>(null)}
    var title by remember(id){mutableStateOf("Private media")}
    var video by remember(id){mutableStateOf(false)}
    var failed by remember(id){mutableStateOf(false)}
    var menu by remember{mutableStateOf(false)}
    LaunchedEffect(id){
        try{title=vault.name(id);video=vault.isVideo(id);thumb=vault.thumbnail(id,video)}
        catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    val interaction=remember{MutableInteractionSource()}
    val thumbContent:@Composable (Modifier)->Unit={size->
        Box(size.background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
            val bitmap=thumb
            if(bitmap!=null)Image(bitmap.asImageBitmap(),title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Icon(if(video)Icons.Default.PlayCircle else if(failed)Icons.Default.Lock else Icons.Default.Image,null,Modifier.size(30.dp))
            if(video)Icon(Icons.Default.PlayCircle,null,Modifier.align(Alignment.BottomStart).padding(6.dp),tint=Color.White)
            SelectionBadge(selected,false,Modifier.fillMaxSize())
        }
    }
    val actions:@Composable ()->Unit={
        Box{
            IconButton({menu=true},enabled=enabled){Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh,shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(30.dp)){Box(contentAlignment=Alignment.Center){Icon(Icons.Default.MoreVert,"Private media actions")}}}
            DropdownMenu(menu,{menu=false}){
                DropdownMenuItem(text={Text(if(inTrash)"Restore to Vault" else "Return to Gallery")},leadingIcon={Icon(Icons.Default.Restore,null)},onClick={menu=false;onReturn()})
                DropdownMenuItem(text={Text(if(inTrash)"Delete permanently" else "Move to Trash")},leadingIcon={Icon(Icons.Default.DeleteOutline,null)},onClick={menu=false;onDelete()})
            }
        }
    }
    Card(modifier=modifier.galleryPress(interaction,enabled).combinedClickable(enabled=enabled,interactionSource=interaction,indication=LocalIndication.current,onClick=onView,onLongClick=onLong),shape=MaterialTheme.shapes.large){
        if(layout==GalleryLayout.List){
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Surface(shape=MaterialTheme.shapes.medium){thumbContent(Modifier.size(76.dp))}
                Column(Modifier.weight(1f)){Text(title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall);Text(if(video)"Video" else "Photo",style=MaterialTheme.typography.labelSmall)}
                if(!selectionMode)actions()
            }
        }else{
            Box{
                thumbContent(Modifier.fillMaxWidth().aspectRatio(if(layout==GalleryLayout.Cards)1.15f else 1f))
                if(!selectionMode)Box(Modifier.align(Alignment.TopEnd)){actions()}
            }
            if(layout==GalleryLayout.Cards)Text(title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium,modifier=Modifier.padding(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun VaultFullViewer(vault:EncryptedVault,id:String,enabled:Boolean,onClose:()->Unit,onReturn:()->Unit,onDelete:()->Unit,onUnlock:()->Unit,favorite:Boolean,onFavorite:()->Unit,onShare:()->Unit,onEdit:()->Unit,inTrash:Boolean=false){
    var title by remember(id){mutableStateOf("Private media")}
    var bitmap by remember(id){mutableStateOf<Bitmap?>(null)}
    var source by remember(id){mutableStateOf<MediaDataSource?>(null)}
    var isVideo by remember(id){mutableStateOf(false)}
    var failure by remember(id){mutableStateOf("")}
    var chrome by remember(id){mutableStateOf(true)}
    var zoom by remember(id){mutableFloatStateOf(1f)}
    val zoomAnimated by animateFloatAsState(zoom,MaterialTheme.motionScheme.fastSpatialSpec<Float>(),label="privateZoom")
    var closing by remember(id){mutableStateOf(false)}
    val progress=remember(id){Animatable(0f)}
    val closeCallback by rememberUpdatedState(onClose)
    LaunchedEffect(closing){progress.animateTo(if(closing)0f else 1f,tween(if(closing)260 else 340,easing=GalleryMotion.Ease));if(closing)closeCallback()}
    fun close(){if(enabled)closing=true}
    val transform=rememberTransformableState{scale,_,_->zoom=(zoom*scale).coerceIn(1f,4f)}
    LaunchedEffect(id){
        try{
            title=vault.name(id)
            isVideo=vault.isVideo(id);if(isVideo)source=vault.openVideo(id) else bitmap=vault.imagePreview(id,1440)
        }catch(e:CancellationException){throw e}catch(e:Exception){failure=e.localizedMessage?:"Unable to open private media. Unlock again."}
    }
    val activeSource=source
    DisposableEffect(activeSource){onDispose{runCatching{activeSource?.close()}}}
    Dialog(onDismissRequest={close()},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn,usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds().graphicsLayer{alpha=progress.value},contentAlignment=Alignment.Center){
            val image=bitmap
            if(activeSource!=null)GalleryVideoPlayer(source=activeSource,modifier=Modifier.fillMaxSize(),controls=chrome,controlsBottom=82.dp,onTap={chrome=!chrome},active=enabled&&!closing)
            else if(image!=null)Image(image.asImageBitmap(),title,Modifier.fillMaxSize().pointerInput(id){detectTapGestures(onTap={chrome=!chrome},onDoubleTap={zoom=if(zoom>1.1f)1f else 2.5f})}.transformable(transform).graphicsLayer{scaleX=zoomAnimated*(.92f+.08f*progress.value);scaleY=scaleX},contentScale=ContentScale.Fit)
            else if(failure.isNotBlank())Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.padding(24.dp)){Text(failure,color=Color.White);TextButton(onUnlock){Text("Unlock again")}}
            else CircularProgressIndicator()
            VaultViewerChrome(visible=(chrome||failure.isNotBlank())&&!closing,title=title,enabled=enabled&&!closing,onClose={close()},onReturn=onReturn,onDelete=onDelete,modifier=Modifier.fillMaxSize(),favorite=favorite,onFavorite=onFavorite,onShare=onShare,onEdit=onEdit,isVideo=isVideo,ready=image!=null||activeSource!=null,inTrash=inTrash)
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun VaultViewerChrome(visible:Boolean,title:String,enabled:Boolean,onClose:()->Unit,onReturn:()->Unit,onDelete:()->Unit,modifier:Modifier,favorite:Boolean,onFavorite:()->Unit,onShare:()->Unit,onEdit:()->Unit,isVideo:Boolean,ready:Boolean,inTrash:Boolean){
    Box(modifier){
        AnimatedVisibility(visible,Modifier.align(Alignment.TopCenter),enter=fadeIn(tween(220))+slideInVertically(tween(280,easing=GalleryMotion.Ease)){-it},exit=fadeOut(tween(180))+slideOutVertically(tween(250,easing=GalleryMotion.Ease)){-it}){
            GalleryTopBar(title={Text(title,maxLines=1,overflow=TextOverflow.Ellipsis)},navigationIcon={IconButton(onClose,enabled=enabled){Icon(Icons.Default.ArrowBack,"Back")}},tonal=true)
        }
        AnimatedVisibility(visible,Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(220))+slideInVertically(tween(280,easing=GalleryMotion.Ease)){it},exit=fadeOut(tween(180))+slideOutVertically(tween(250,easing=GalleryMotion.Ease)){it}){
            Surface(shape=MaterialTheme.shapes.extraLarge,color=galleryActionColor(),contentColor=galleryActionContentColor(),modifier=Modifier.fillMaxWidth().padding(8.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                    if(!inTrash){
                    ViewerAction(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,"Favorite",onFavorite,Modifier.weight(1f),tonal=true,enabled=enabled&&ready,active=favorite)
                    ViewerAction(Icons.Default.Share,"Share",onShare,Modifier.weight(1f),tonal=true,enabled=enabled&&ready)
                    if(!isVideo)ViewerAction(Icons.Default.Edit,"Edit",onEdit,Modifier.weight(1f),tonal=true,enabled=enabled&&ready)
                    }
                    ViewerAction(Icons.Default.Restore,if(inTrash)"Restore" else "Return",onReturn,Modifier.weight(1f),tonal=true,enabled=enabled&&(ready||inTrash))
                    ViewerAction(Icons.Default.DeleteOutline,if(inTrash)"Delete" else "Trash",onDelete,Modifier.weight(1f),tonal=true,enabled=enabled,destructive=true)
                }
            }
        }
    }
}
