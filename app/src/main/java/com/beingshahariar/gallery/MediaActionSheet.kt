package com.beingshahariar.gallery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal enum class MediaSheetAction { Trash, Restore, Delete }

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MediaActionSheet(
    action:MediaSheetAction,count:Int,onDismiss:()->Unit,onConfirm:()->Unit,
    hasTags:Boolean=false,alternativeLabel:String?=null,onAlternative:(()->Unit)?=null,
    primaryOverride:String?=null,descriptionOverride:String?=null,titleOverride:String?=null
){
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val scope=rememberCoroutineScope()
    var submitting by remember{mutableStateOf(false)}
    val progress=remember{Animatable(0f)}
    LaunchedEffect(Unit){progress.animateTo(1f,tween(430,easing=GalleryMotion.Ease))}
    val subject=if(hasTags){if(count==1)"item" else "items"}else{if(count==1)"file" else "files"}
    val title=titleOverride?:when(action){
        MediaSheetAction.Trash->if(hasTags)"Move to Trash" else if(count==1)"File will move to Trash" else "Files will move to Trash"
        MediaSheetAction.Restore->"Restore from Trash?"
        MediaSheetAction.Delete->"Delete permanently?"
    }
    val description=descriptionOverride?:when(action){
        MediaSheetAction.Trash->"Files in Trash are not permanently deleted. You can restore them until their Trash expiry (usually up to 30 days)."
        MediaSheetAction.Restore->"The selected items will return to your Gallery or their original collections."
        MediaSheetAction.Delete->"The selected items will be permanently deleted. This cannot be undone."
    }
    val button=primaryOverride?:when(action){
        MediaSheetAction.Trash->"Move "+count+" "+subject+" to Trash"
        MediaSheetAction.Restore->"Restore "+count+" "+subject
        MediaSheetAction.Delete->"Delete "+count+" "+subject+" permanently"
    }
    val icon=when(action){MediaSheetAction.Trash->Icons.Default.DeleteOutline;MediaSheetAction.Restore->Icons.Default.Restore;MediaSheetAction.Delete->Icons.Default.DeleteForever}
    fun finish(callback:()->Unit){if(!submitting){submitting=true;scope.launch{state.hide();callback()}}}
    ModalBottomSheet(onDismissRequest={if(!submitting)onDismiss()},sheetState=state,shape=MaterialTheme.shapes.extraLarge,containerColor=MaterialTheme.colorScheme.surfaceContainerHigh,dragHandle={BottomSheetDefaults.DragHandle()}){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
            Surface(shape=MaterialTheme.shapes.extraLarge,color=if(action==MediaSheetAction.Delete)MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.size(84.dp).graphicsLayer{
                scaleX=.8f+.2f*progress.value;scaleY=scaleX;rotationZ=-12f*(1f-progress.value);translationY=12.dp.toPx()*(1f-progress.value)
            }){
                Box(contentAlignment=Alignment.Center){Icon(icon,null,Modifier.size(46.dp),tint=if(action==MediaSheetAction.Delete)MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer)}
            }
            Text(title,style=MaterialTheme.typography.headlineSmall,textAlign=TextAlign.Center)
            Text(description,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
            Button(onClick={finish(onConfirm)},enabled=count>0&&!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),colors=if(action==MediaSheetAction.Delete)ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error,contentColor=MaterialTheme.colorScheme.onError)else ButtonDefaults.buttonColors()){
                Icon(icon,null,Modifier.size(21.dp));Spacer(Modifier.width(10.dp));Text(button,textAlign=TextAlign.Center)
            }
            if(alternativeLabel!=null&&onAlternative!=null)OutlinedButton(onClick={finish(onAlternative)},enabled=!submitting,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text(alternativeLabel)}
            TextButton(onClick={finish(onDismiss)},enabled=!submitting){Text("Cancel")}
        }
    }
}
