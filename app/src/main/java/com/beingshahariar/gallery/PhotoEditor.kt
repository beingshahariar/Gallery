package com.beingshahariar.gallery

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun PhotoEditor(item:MediaItem,onBack:()->Unit,onSaved:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var original by remember{mutableStateOf<Bitmap?>(null)}
    var bitmap by remember{mutableStateOf<Bitmap?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    LaunchedEffect(item.uri){
        try{
            val result=withContext(Dispatchers.IO){
                val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                context.contentResolver.openInputStream(item.uri)?.use{BitmapFactory.decodeStream(it,null,opts)}
                var sample=1
                while(maxOf(opts.outWidth,opts.outHeight)/sample>4096)sample*=2
                context.contentResolver.openInputStream(item.uri)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Cannot decode image")
            }
            original=result;bitmap=result
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Unable to load image"}
    }
    fun transform(operation:(Bitmap)->Bitmap){
        val source=bitmap?:return
        if(busy)return
        busy=true
        scope.launch{try{bitmap=withContext(Dispatchers.Default){operation(source)}}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Edit failed"}finally{busy=false}}
    }
    Scaffold(topBar={TopAppBar(title={Text("Edit photo")},navigationIcon={IconButton(onBack){Icon(Icons.Default.ArrowBack,"Back")}},actions={TextButton(enabled=bitmap!=null&&!busy,onClick={
        val image=bitmap?:return@TextButton
        busy=true
        scope.launch{try{withContext(Dispatchers.IO){
            val resolver=context.contentResolver
            val uri=resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),ContentValues().apply{put(MediaStore.Images.Media.DISPLAY_NAME,"Gallery_edit_"+System.currentTimeMillis()+".jpg");put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Gallery");put(MediaStore.Images.Media.IS_PENDING,1)})?:error("Unable to create image")
            try{resolver.openOutputStream(uri)?.use{check(image.compress(Bitmap.CompressFormat.JPEG,95,it))}?:error("Unable to write image");resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)}catch(e:Exception){resolver.delete(uri,null,null);throw e}
        };onSaved()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Save failed"}finally{busy=false}}
    }){Text("Save copy")}})}){padding->
        Column(Modifier.padding(padding).fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
            val b=bitmap
            if(b!=null)Image(b.asImageBitmap(),"Edited photo",Modifier.weight(1f).fillMaxWidth(),contentScale=ContentScale.Fit)else Box(Modifier.weight(1f),contentAlignment=Alignment.Center){if(error.isBlank())CircularProgressIndicator()}
            if(error.isNotBlank())Text(error)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()){
                TextButton(enabled=!busy&&b!=null,onClick={transform{Bitmap.createBitmap(it,0,0,it.width,it.height,Matrix().apply{postRotate(90f)},true)}}){Text("Rotate")}
                TextButton(enabled=!busy&&b!=null,onClick={transform{Bitmap.createBitmap(it,0,0,it.width,it.height,Matrix().apply{postScale(-1f,1f)},true)}}){Text("Mirror")}
                TextButton(enabled=!busy&&b!=null,onClick={transform{val side=minOf(it.width,it.height);Bitmap.createBitmap(it,(it.width-side)/2,(it.height-side)/2,side,side)}}){Text("Square crop")}
                TextButton(enabled=!busy&&original!=null,onClick={bitmap=original}){Text("Reset")}
            }
            Text("Saves a new JPEG, up to 4096 pixels per side. Original is unchanged.",Modifier.padding(12.dp),style=MaterialTheme.typography.bodySmall)
        }
    }
}
