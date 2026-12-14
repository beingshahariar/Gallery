package com.beingshahariar.gallery

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.*

private data class Fit(val x:Float,val y:Float,val w:Float,val h:Float) {
    fun point(p:Offset,b:Bitmap)=Offset(((p.x-x)/w).coerceIn(0f,1f)*b.width,((p.y-y)/h).coerceIn(0f,1f)*b.height)
}
private fun fit(w:Float,h:Float,b:Bitmap):Fit {
    val scale=min(w/b.width,h/b.height)
    val bw=b.width*scale;val bh=b.height*scale
    return Fit((w-bw)/2,(h-bh)/2,bw,bh)
}
private fun editRegion(b:Bitmap,tool:String,a:Offset,z:Offset,label:String):Bitmap {
    val x=min(a.x,z.x).toInt().coerceIn(0,b.width-1)
    val y=min(a.y,z.y).toInt().coerceIn(0,b.height-1)
    val right=ceil(max(a.x,z.x)).toInt().coerceIn(x+1,b.width)
    val bottom=ceil(max(a.y,z.y)).toInt().coerceIn(y+1,b.height)
    if(tool=="Crop") return Bitmap.createBitmap(b,x,y,right-x,bottom-y)
    val out=b.copy(Bitmap.Config.ARGB_8888,true)?:error("Unable to copy bitmap")
    val canvas=BitmapCanvas(out)
    val stroke=max(4f,min(b.width,b.height)*.008f)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.RED;strokeWidth=stroke;strokeCap=Paint.Cap.ROUND}
    when(tool){
        "Redact" -> {paint.color=android.graphics.Color.BLACK;paint.isAntiAlias=false;canvas.drawRect(x.toFloat(),y.toFloat(),right.toFloat(),bottom.toFloat(),paint)}
        "Highlight" -> {paint.color=0x66FFFF00;canvas.drawRect(x.toFloat(),y.toFloat(),right.toFloat(),bottom.toFloat(),paint)}
        "Arrow" -> {canvas.drawLine(a.x,a.y,z.x,z.y,paint);val angle=atan2(z.y-a.y,z.x-a.x);val head=stroke*5;for(d in listOf(-.55f,.55f))canvas.drawLine(z.x,z.y,z.x-head*cos(angle+d),z.y-head*sin(angle+d),paint)}
        "Draw" -> canvas.drawLine(a.x,a.y,z.x,z.y,paint)
        "Text" -> {paint.textSize=max(22f,stroke*4);paint.color=android.graphics.Color.WHITE;paint.setShadowLayer(stroke,0f,0f,android.graphics.Color.BLACK);canvas.drawText(label.take(120),a.x,a.y.coerceAtLeast(paint.textSize),paint)}
        "Pixelate" -> {
            val part=Bitmap.createBitmap(b,x,y,right-x,bottom-y)
            val small=Bitmap.createScaledBitmap(part,max(1,part.width/24),max(1,part.height/24),true)
            canvas.drawBitmap(small,null,Rect(x,y,right,bottom),Paint().apply{isFilterBitmap=false})
        }
    }
    return out
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun PhotoEditor(item:MediaItem,onBack:()->Unit,onSaved:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var original by remember{mutableStateOf<Bitmap?>(null)}
    var bitmap by remember{mutableStateOf<Bitmap?>(null)}
    var previous by remember{mutableStateOf<Bitmap?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var tool by remember{mutableStateOf("Crop")}
    var label by remember{mutableStateOf("")}
    var quality by remember{mutableFloatStateOf(95f)}
    var start by remember{mutableStateOf<Offset?>(null)}
    var end by remember{mutableStateOf<Offset?>(null)}
    LaunchedEffect(item.uri){
        try{
            val result=withContext(Dispatchers.IO){
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,item.uri)){decoder,info,_->
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale=min(1f,4096f/max(info.size.width,info.size.height))
                    decoder.setTargetSize(max(1,(info.size.width*scale).toInt()),max(1,(info.size.height*scale).toInt()))
                }
            }
            original=result;bitmap=result
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Unable to load image"}
    }
    fun transform(operation:(Bitmap)->Bitmap){
        val source=bitmap?:return
        if(busy)return
        busy=true;error=""
        scope.launch{try{val edited=withContext(Dispatchers.Default){operation(source)};previous=source;bitmap=edited}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Edit failed"}finally{busy=false}}
    }
    fun save(pdf:Boolean){
        val image=bitmap?:return
        if(busy)return
        busy=true;error=""
        scope.launch{try{
            withContext(Dispatchers.IO){
                val resolver=context.contentResolver
                val name="Gallery_edit_"+System.currentTimeMillis()+(if(pdf)".pdf" else ".jpg")
                val collection=if(pdf)MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri=resolver.insert(collection,ContentValues().apply{put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,if(pdf)"application/pdf" else "image/jpeg");put(MediaStore.MediaColumns.RELATIVE_PATH,if(pdf)"Download/Gallery" else "Pictures/Gallery");put(MediaStore.MediaColumns.IS_PENDING,1)})?:error("Unable to create file")
                try{
                    resolver.openOutputStream(uri)?.use{out->
                        if(pdf){
                            val doc=PdfDocument()
                            try{
                                val scale=min(1f,1200f/max(image.width,image.height))
                                val w=max(1,(image.width*scale).toInt());val h=max(1,(image.height*scale).toInt())
                                val page=doc.startPage(PdfDocument.PageInfo.Builder(w,h,1).create())
                                page.canvas.drawBitmap(image,null,Rect(0,0,w,h),Paint(Paint.FILTER_BITMAP_FLAG))
                                doc.finishPage(page);doc.writeTo(out)
                            } finally { doc.close() }
                        }else check(image.compress(Bitmap.CompressFormat.JPEG,quality.toInt(),out))
                    }?:error("Unable to write file")
                    resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)
                }catch(e:Exception){resolver.delete(uri,null,null);throw e}
            }
            if(pdf)error="PDF saved to Downloads/Gallery" else onSaved()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=e.localizedMessage?:"Save failed"}finally{busy=false}}
    }
    Scaffold(modifier=Modifier.galleryEntrance(item.key),topBar={TopAppBar(title={Text("Edit photo")},navigationIcon={IconButton(onBack){Icon(Icons.Default.ArrowBack,"Back")}},actions={TextButton(enabled=bitmap!=null&&!busy,onClick={save(false)}){Text("Save copy")}})}){padding->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
            val b=bitmap
            if(b!=null){
                val image=remember(b){b.asImageBitmap()}
                Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(b,tool,label,busy){
                    if(!busy)detectDragGestures(onDragStart={start=it;end=it},onDragCancel={start=null;end=null},onDragEnd={
                        val a=start;val z=end
                        if(a!=null&&z!=null&&size.width>0&&size.height>0&&(tool=="Text"&&label.isNotBlank()||(z-a).getDistance()>4f)){
                            val rect=fit(size.width.toFloat(),size.height.toFloat(),b)
                            transform{editRegion(it,tool,rect.point(a,b),rect.point(z,b),label)}
                        }
                        start=null;end=null
                    }){change,_->end=change.position;change.consume()}
                }){
                    val r=fit(size.width,size.height,b)
                    drawImage(image,dstOffset=IntOffset(r.x.roundToInt(),r.y.roundToInt()),dstSize=IntSize(max(1,r.w.roundToInt()),max(1,r.h.roundToInt())))
                    val a=start;val z=end
                    if(a!=null&&z!=null){
                        if(tool=="Arrow"||tool=="Draw")drawLine(Color.Red,a,z,4f)
                        else drawRect(if(tool=="Redact")Color.Black else Color.Yellow.copy(alpha=.45f),topLeft=Offset(min(a.x,z.x),min(a.y,z.y)),size=Size(abs(z.x-a.x),abs(z.y-a.y)))
                    }
                }
            }else Box(Modifier.weight(1f),contentAlignment=Alignment.Center){if(error.isBlank())CircularProgressIndicator()}
            if(error.isNotBlank())Text(error,style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState())){listOf("Crop","Draw","Arrow","Highlight","Redact","Pixelate","Text").forEach{t->FilterChip(tool==t,{tool=t},{Text(t)},modifier=Modifier.padding(end=4.dp),enabled=!busy)}}
            AnimatedVisibility(visible=tool=="Text",enter=fadeIn(tween(180))+expandVertically(tween(280,easing=GalleryMotion.Ease)),exit=fadeOut(tween(130))+shrinkVertically(tween(220))){OutlinedTextField(label,{label=it},label={Text("Annotation text")},singleLine=true,modifier=Modifier.fillMaxWidth())}
            Text(if(tool=="Redact")"Drag over sensitive content. Saved copy has opaque pixels; original remains unchanged." else "Drag on the photo to apply "+tool.lowercase()+".",style=MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState())){
                TextButton(enabled=!busy&&b!=null,onClick={transform{Bitmap.createBitmap(it,0,0,it.width,it.height,Matrix().apply{postRotate(90f)},true)}}){Text("Rotate")}
                TextButton(enabled=!busy&&b!=null,onClick={transform{Bitmap.createBitmap(it,0,0,it.width,it.height,Matrix().apply{postScale(-1f,1f)},true)}}){Text("Mirror")}
                TextButton(enabled=!busy&&previous!=null,onClick={bitmap=previous;previous=null}){Text("Undo")}
                TextButton(enabled=!busy&&original!=null,onClick={bitmap=original;previous=null}){Text("Reset")}
                TextButton(enabled=!busy&&b!=null,onClick={save(true)}){Text("Export PDF")}
            }
            Row(verticalAlignment=Alignment.CenterVertically){Text("JPEG "+quality.toInt()+"%");Slider(quality,{quality=it},valueRange=20f..100f,modifier=Modifier.weight(1f),enabled=!busy)}
            Text("New copy only · maximum 4096 px · pixelation is not secure redaction.",style=MaterialTheme.typography.bodySmall)
        }
    }
}
