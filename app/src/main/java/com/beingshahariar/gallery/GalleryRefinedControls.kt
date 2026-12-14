package com.beingshahariar.gallery

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable internal fun SelectionBadge(visible:Boolean,trash:Boolean,modifier:Modifier=Modifier){
    AnimatedVisibility(visible,modifier,enter=fadeIn(tween(190,easing=GalleryMotion.Ease)),exit=fadeOut(tween(230,easing=GalleryMotion.Ease))){
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.27f)),contentAlignment=Alignment.Center){
            Surface(color=MaterialTheme.colorScheme.primary,shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(if(trash)46.dp else 36.dp)){
                Box(contentAlignment=Alignment.Center){Icon(Icons.Default.Check,"Selected",tint=MaterialTheme.colorScheme.onPrimary,modifier=Modifier.size(26.dp))}
            }
        }
    }
}

@Composable internal fun SelectionActionBar(visible:Boolean,count:Int,trash:Boolean,onAll:()->Unit,onRestore:()->Unit,onDelete:()->Unit,onCancel:()->Unit,onSmart:(()->Unit)?=null,privateMode:Boolean=false){
    var last by remember{mutableIntStateOf(count)}
    SideEffect{if(visible)last=count}
    val displayCount=if(visible)count else last
    AnimatedVisibility(visible,enter=slideInVertically(tween(340,delayMillis=120,easing=GalleryMotion.Ease),initialOffsetY={it})+fadeIn(tween(240,delayMillis=120)),exit=slideOutVertically(tween(260,easing=GalleryMotion.Ease),targetOffsetY={it})+fadeOut(tween(180))){
        Surface(shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.surfaceContainerHigh,modifier=Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp)){
            Row(Modifier.padding(6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                Surface(color=MaterialTheme.colorScheme.primaryContainer,shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(42.dp)){
                    Box(contentAlignment=Alignment.Center){AnimatedContent(displayCount,transitionSpec={ (scaleIn(tween(180))+fadeIn()) togetherWith (scaleOut(tween(120))+fadeOut()) },label="selectionCount"){Text(it.toString(),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onPrimaryContainer)}}
                }
                ViewerAction(Icons.Default.SelectAll,"Select All",onAll,Modifier.weight(1f),enabled=visible)
                if(trash||privateMode)ViewerAction(Icons.Default.Restore,"Restore",onRestore,Modifier.weight(1f),enabled=visible&&displayCount>0)
                if(onSmart!=null)ViewerAction(Icons.Default.DriveFileMove,"Move",onSmart,Modifier.weight(1f),enabled=visible&&displayCount>0)
                Surface(color=MaterialTheme.colorScheme.errorContainer,shape=MaterialTheme.shapes.large,modifier=Modifier.weight(1f)){
                    ViewerAction(Icons.Default.DeleteOutline,if(trash||privateMode)"Delete" else "Trash",onDelete,enabled=visible&&displayCount>0,destructive=true)
                }
                ViewerAction(Icons.Default.Close,"Cancel",onCancel,Modifier.weight(1f),enabled=visible)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun VaultActionSheet(onDismiss:()->Unit,onMove:()->Unit,onCopy:()->Unit){
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val scope=rememberCoroutineScope()
    var submitting by remember{mutableStateOf(false)}
    fun finish(action:()->Unit){if(!submitting){submitting=true;scope.launch{state.hide();action()}}}
    ModalBottomSheet(onDismissRequest={if(!submitting)onDismiss()},sheetState=state,shape=MaterialTheme.shapes.extraLarge){
        Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
            Surface(color=MaterialTheme.colorScheme.primaryContainer,shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(76.dp)){
                Box(contentAlignment=Alignment.Center){Icon(Icons.Default.Lock,null,Modifier.size(38.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)}
            }
            Text("Send to Private Vault?",style=MaterialTheme.typography.headlineSmall)
            Text("Move encrypts and verifies the media before removing the original. Copy keeps the original. Authentication is required.",textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Button({finish(onMove)},enabled=!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)){Text("Move to Vault")}
            OutlinedButton({finish(onCopy)},enabled=!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text("Copy to Vault")}
            TextButton({finish(onDismiss)},enabled=!submitting){Text("Cancel")}
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TemporaryActionSheet(choices:List<Pair<String,Long>>,selected:Long,onSelect:(Long)->Unit,remaining:String?,marked:Boolean,onDismiss:()->Unit,onConfirm:()->Unit,onRemove:()->Unit){
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val scope=rememberCoroutineScope()
    var submitting by remember{mutableStateOf(false)}
    fun finish(action:()->Unit){if(!submitting){submitting=true;scope.launch{state.hide();action()}}}
    ModalBottomSheet(onDismissRequest={if(!submitting)onDismiss()},sheetState=state,shape=MaterialTheme.shapes.extraLarge){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
            Icon(Icons.Default.Schedule,null,Modifier.size(40.dp),tint=MaterialTheme.colorScheme.primary)
            Text("Mark temporary",style=MaterialTheme.typography.headlineSmall)
            Text("Choose a duration. Expired screenshots stay available for review.",textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(remaining!=null)Text(remaining,style=MaterialTheme.typography.labelLarge)
            Column(Modifier.fillMaxWidth().heightIn(max=260.dp).verticalScroll(rememberScrollState())){
                choices.forEach{(label,ms)->Row(Modifier.fillMaxWidth().galleryClickable{onSelect(ms)},verticalAlignment=Alignment.CenterVertically){RadioButton(selected==ms,{onSelect(ms)});Text(label)}}
            }
            Button({finish(onConfirm)},enabled=!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)){Text("Mark temporary")}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){if(marked)TextButton({finish(onRemove)},enabled=!submitting){Text("Remove timer")};TextButton({finish(onDismiss)},enabled=!submitting){Text("Cancel")}}
        }
    }
}

/** Independent thumbnail favorite toggle; does not open the media viewer. */
@Composable internal fun FavoriteThumbnailButton(visible:Boolean,checked:Boolean,onToggle:()->Unit,modifier:Modifier=Modifier){
    AnimatedVisibility(visible,modifier,enter=fadeIn(tween(180)),exit=fadeOut(tween(180))){
        IconToggleButton(checked=checked,onCheckedChange={onToggle()},enabled=visible,modifier=Modifier.size(48.dp)){
            Surface(color=if(checked)MaterialTheme.colorScheme.primaryContainer else Color.Black.copy(alpha=.52f),shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(32.dp)){
                Box(contentAlignment=Alignment.Center){
                    Icon(if(checked)Icons.Default.Favorite else Icons.Default.FavoriteBorder,if(checked)"Remove from Favorites" else "Add to Favorites",tint=if(checked)MaterialTheme.colorScheme.onPrimaryContainer else Color.White,modifier=Modifier.size(19.dp))
                }
            }
        }
    }
}
