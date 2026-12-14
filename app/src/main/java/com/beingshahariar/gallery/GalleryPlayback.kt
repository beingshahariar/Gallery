package com.beingshahariar.gallery

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

internal fun videoTime(ms:Int):String{
    val seconds=ms.coerceAtLeast(0)/1000
    return if(seconds>=3600)String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,(seconds%3600)/60,seconds%60)
    else String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun GalleryZoomPhoto(item:MediaItem,modifier:Modifier=Modifier,refreshKey:Int=0,onTap:()->Unit,onZoomChanged:(Boolean)->Unit){
    val context=LocalContext.current
    val currentTap by rememberUpdatedState(onTap)
    val request=remember(item.uri,item.modified,item.bytes,refreshKey){ImageRequest.Builder(context).data(item.uri).memoryCacheKey(item.key+":"+item.modified+":"+item.bytes+":"+refreshKey).crossfade(120).build()}
    var zoom by remember(item.key){mutableFloatStateOf(1f)}
    var offset by remember(item.key){mutableStateOf(Offset.Zero)}
    var bounds by remember{mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)}
    val scope=rememberCoroutineScope()
    var zoomJob by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    fun clamp(p:Offset,z:Float):Offset{
        val x=(bounds.width*(z-1)/2).coerceAtLeast(0f)
        val y=(bounds.height*(z-1)/2).coerceAtLeast(0f)
        return Offset(p.x.coerceIn(-x,x),p.y.coerceIn(-y,y))
    }
    val transform=rememberTransformableState{change,pan,_->
        zoomJob?.cancel()
        zoom=(zoom*change).coerceIn(1f,5f)
        offset=if(zoom<=1.01f)Offset.Zero else clamp(offset+pan,zoom)
    }
    LaunchedEffect(zoom>1.01f){onZoomChanged(zoom>1.01f)}
    DisposableEffect(item.key){onDispose{zoomJob?.cancel();onZoomChanged(false)}}
    Box(modifier.clipToBounds().onSizeChangedCompat{bounds=it}
        .pointerInput(item.key){
            detectTapGestures(onTap={currentTap()},onDoubleTap={
                zoomJob?.cancel()
                val from=zoom;val fromOffset=offset
                val target=if(zoom>1.01f)1f else 2.5f
                zoomJob=scope.launch{
                    animate(0f,1f,animationSpec=tween(260,easing=GalleryMotion.Ease)){value,_->
                        zoom=from+(target-from)*value
                        offset=clamp(fromOffset*(1f-value),zoom)
                    }
                }
            })
        }.transformable(transform,canPan={zoom>1.01f},lockRotationOnZoomPan=true)){
        AsyncImage(request,item.name,Modifier.fillMaxSize().graphicsLayer{scaleX=zoom;scaleY=zoom;translationX=offset.x;translationY=offset.y},contentScale=ContentScale.Fit)
    }
}
private fun Modifier.onSizeChangedCompat(callback:(androidx.compose.ui.unit.IntSize)->Unit):Modifier =
    this.then(Modifier.onSizeChanged(callback))

/** TextureView + native MediaPlayer: no extra player dependency, and no plaintext temp files for vault playback. */
@Composable internal fun GalleryVideoPlayer(
    uri:Uri?=null,source:MediaDataSource?=null,modifier:Modifier=Modifier,
    controls:Boolean=true,onTap:()->Unit={},active:Boolean=true,controlsBottom:androidx.compose.ui.unit.Dp=0.dp
){
    val context=LocalContext.current
    val player=remember(uri,source){MediaPlayer()}
    var prepared by remember(player){mutableStateOf(false)}
    var playing by remember(player){mutableStateOf(false)}
    var duration by remember(player){mutableIntStateOf(0)}
    var position by remember(player){mutableIntStateOf(0)}
    var dragging by remember(player){mutableStateOf(false)}
    var ratio by remember(player){mutableFloatStateOf(16f/9f)}
    var error by remember(player){mutableStateOf("")}
    var surface by remember(player){mutableStateOf<Surface?>(null)}
    var released by remember(player){mutableStateOf(false)}
    val owner=context as? LifecycleOwner
    var foreground by remember(player){mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)?:true)}
    val shouldPlay by rememberUpdatedState(active)
    val currentTap by rememberUpdatedState(onTap)
    fun pause(){if(!released&&prepared){runCatching{player.pause()};playing=false}}
    fun resume(){if(!released&&prepared&&error.isBlank()&&shouldPlay&&foreground){runCatching{player.start()}.onSuccess{playing=true}}}
    fun seek(ms:Int){if(!released&&prepared){val p=ms.coerceIn(0,duration);runCatching{player.seekTo(p.toLong(),MediaPlayer.SEEK_CLOSEST_SYNC)};position=p}}
    DisposableEffect(player){
        player.setOnPreparedListener{p->
            if(!released){prepared=true;duration=p.duration.coerceAtLeast(0);if(surface!=null)resume()}
        }
        player.setOnVideoSizeChangedListener{_,w,h->if(w>0&&h>0)ratio=w.toFloat()/h}
        player.setOnCompletionListener{playing=false;position=duration}
        player.setOnErrorListener{_,_,_->error="Unable to play this video. The original file has not been changed.";playing=false;prepared=false;true}
        try{
            if(source!=null)player.setDataSource(source)else if(uri!=null)player.setDataSource(context,uri)else error("No video source")
            player.prepareAsync()
        }catch(e:Exception){error=e.localizedMessage?:"Unable to open video"}
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_RESUME)foreground=true
            if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP){foreground=false;pause()}
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose{
            owner?.lifecycle?.removeObserver(observer)
            released=true
            runCatching{player.release()}
            surface?.release();surface=null
            runCatching{source?.close()}
        }
    }
    LaunchedEffect(active){if(!active)pause()}
    LaunchedEffect(player,prepared,foreground,active){
        while(prepared&&!released&&foreground&&active){
            if(!dragging){runCatching{player.currentPosition}.onSuccess{position=it.coerceAtLeast(0)};runCatching{player.isPlaying}.onSuccess{playing=it}}
            delay(200)
        }
    }
    BoxWithConstraints(modifier.background(Color.Black).pointerInput(Unit){detectTapGestures(onTap={currentTap()})},contentAlignment=Alignment.Center){
        val width=if(maxHeight.value>0f&&maxWidth/maxHeight>ratio)maxHeight*ratio else maxWidth
        val height=if(maxHeight.value>0f&&maxWidth/maxHeight>ratio)maxHeight else maxWidth/ratio
        AndroidView(factory={ctx->
            TextureView(ctx).apply{
                setOnClickListener{currentTap()}
                surfaceTextureListener=object:TextureView.SurfaceTextureListener{
                    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
                        if(released)return
                        surface?.release()
                        val s=Surface(texture);surface=s;runCatching{player.setSurface(s)}
                        if(prepared)resume()
                    }
                    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int){}
                    override fun onSurfaceTextureUpdated(texture:SurfaceTexture){}
                    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean{
                        if(!released){pause();runCatching{player.setSurface(null)}}
                        surface?.release();surface=null;return true
                    }
                }
            }
        },modifier=Modifier.size(width,height))
        if(error.isNotBlank())Text(error,color=Color.White,modifier=Modifier.padding(16.dp))
        else if(!prepared)CircularProgressIndicator(color=Color.White)
        VideoControls(visible=controls&&prepared,playing=playing,duration=duration,position=position,
            onPlay={if(playing)pause()else{if(position>=duration&&duration>0)seek(0);resume()}},
            onSeek={position=it;dragging=true},onSeekDone={seek(position);dragging=false},
            onSkip={seek(position+it)},modifier=Modifier.align(Alignment.BottomCenter).padding(bottom=controlsBottom))
    }
}
@Composable private fun VideoControls(visible:Boolean,playing:Boolean,duration:Int,position:Int,onPlay:()->Unit,onSeek:(Int)->Unit,onSeekDone:()->Unit,onSkip:(Int)->Unit,modifier:Modifier){
    AnimatedVisibility(visible=visible,modifier=modifier,enter=fadeIn(tween(220)),exit=fadeOut(tween(180))){
        Surface(color=Color.Black.copy(alpha=.76f),shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().padding(8.dp)){
            Column(Modifier.padding(horizontal=12.dp,vertical=4.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                    IconButton({onSkip(-10000)}){Icon(Icons.Default.Replay10,"Back 10 seconds",tint=Color.White)}
                    IconButton(onPlay){Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,if(playing)"Pause" else "Play",tint=Color.White,modifier=Modifier.size(30.dp))}
                    IconButton({onSkip(10000)}){Icon(Icons.Default.Forward10,"Forward 10 seconds",tint=Color.White)}
                }
                Slider(value=position.toFloat().coerceIn(0f,duration.coerceAtLeast(1).toFloat()),onValueChange={onSeek(it.toInt())},onValueChangeFinished=onSeekDone,valueRange=0f..duration.coerceAtLeast(1).toFloat(),modifier=Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(videoTime(position),color=Color.White,style=MaterialTheme.typography.labelSmall);Text(videoTime(duration),color=Color.White,style=MaterialTheme.typography.labelSmall)}
            }
        }
    }
}
