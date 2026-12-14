package com.beingshahariar.gallery

import android.content.ContentValues
import android.media.MediaDataSource
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.*
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultPhoto(val name:String,val mime:String,val bytes:ByteArray)
private data class VaultMetadata(val name:String,val mime:String)
class EncryptedVault(private val context:Context){
    private val folder=File(context.noBackupFilesDir,"vault").apply{mkdirs()}
    private val maxImageBytes=64L*1024*1024
    private val maxBytes=4L*1024*1024*1024
    private val blockSize=256*1024
    private val magic=0x47563032
    @Synchronized private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val alias="gallery_vault_v1"
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        check(ids().isEmpty()){ "Vault key unavailable. Existing encrypted files have not been modified." }
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(300,KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            .build())
        return generator.generateKey()
    }
    fun ids()=folder.listFiles()?.filter{it.extension=="enc"&&runCatching{UUID.fromString(it.nameWithoutExtension)}.isSuccess}?.sortedByDescending{it.lastModified()}?.map{it.nameWithoutExtension}.orEmpty()
    private fun file(id:String):File{require(runCatching{UUID.fromString(id)}.isSuccess);return File(folder,id+".enc")}
    private fun aad(id:String,index:Long)=ByteBuffer.allocate(24).putLong(UUID.fromString(id).mostSignificantBits).putLong(UUID.fromString(id).leastSignificantBits).putLong(index).array()
    private fun writeBlock(out:DataOutputStream,key:SecretKey,id:String,index:Long,plain:ByteArray,length:Int){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key);updateAAD(aad(id,index))}
        val encrypted=cipher.doFinal(plain,0,length)
        check(cipher.iv.size==12)
        out.writeInt(encrypted.size);out.write(cipher.iv);out.write(encrypted)
    }
    private fun readBlock(input:DataInput,key:SecretKey,id:String,index:Long):ByteArray{
        val size=input.readInt()
        require(size in 16..(blockSize+16)){"Invalid encrypted record"}
        val iv=ByteArray(12);input.readFully(iv)
        val cipherText=ByteArray(size);input.readFully(cipherText)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,iv));updateAAD(aad(id,index))}
        return cipher.doFinal(cipherText)
    }
    private fun metadata(bytes:ByteArray):VaultMetadata=DataInputStream(ByteArrayInputStream(bytes)).use{
        val name=it.readUTF();val mime=it.readUTF()
        require(name.isNotBlank()&&(mime.startsWith("image/")||mime.startsWith("video/"))&&it.read()==-1){"Invalid encrypted metadata"}
        VaultMetadata(name,mime)
    }
    private suspend fun decode(source:File,id:String,sink:OutputStream):VaultMetadata{
        require(source.length() in 29L..(maxBytes+2L*1024*1024)){"Invalid encrypted file size"}
        val secret=key()
        DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val header=readBlock(input,secret,id,0)
                val meta=try{metadata(header)}finally{header.fill(0)}
                var index=1L;var total=0L
                while(true){
                    currentCoroutineContext().ensureActive()
                    val block=readBlock(input,secret,id,index++)
                    try{
                        if(block.isEmpty()){
                            check(total>0&&input.read()==-1){"Incomplete or modified encrypted file"}
                            return meta
                        }
                        total+=block.size
                        check(total<=if(meta.mime.startsWith("video/"))maxBytes else maxImageBytes){"Media exceeds vault limit"}
                        sink.write(block)
                    }finally{block.fill(0)}
                }
            }
        }
        // Preserve files already encrypted by Gallery v1.0.0.
        require(source.length()<=27L*1024*1024){"Invalid legacy vault file"}
        val bytes=source.readBytes()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,bytes.copyOfRange(0,12)))}
        val plain=cipher.doFinal(bytes,12,bytes.size-12)
        try{
            DataInputStream(ByteArrayInputStream(plain)).use{input->
                val name=input.readUTF();val mime=input.readUTF();val length=input.readInt()
                require(name.isNotBlank()&&mime.startsWith("image/")&&length>0&&length==input.available()){"Invalid legacy image"}
                val buffer=ByteArray(blockSize)
                try{while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;sink.write(buffer,0,n)}}finally{buffer.fill(0)}
                return VaultMetadata(name,mime)
            }
        }finally{plain.fill(0)}
    }
    suspend fun import(item:MediaItem):String=withContext(Dispatchers.IO){
        val prefix=if(item.video)"video/" else "image/"
        val mime=context.contentResolver.getType(item.uri)?.takeIf{it.startsWith(prefix)}?:if(item.video)"video/mp4" else "image/jpeg"
        val limit=if(item.video)maxBytes else maxImageBytes
        val name=item.name.substringAfterLast('/').substringAfterLast('\\').take(240).ifBlank{"Image"}
        val id=UUID.randomUUID().toString()
        val temp=File(folder,id+".tmp")
        val secret=key()
        val originalDigest=MessageDigest.getInstance("SHA-256")
        val header=ByteArrayOutputStream().also{DataOutputStream(it).use{d->d.writeUTF(name);d.writeUTF(mime)}}.toByteArray()
        var total=0L
        try{
            FileOutputStream(temp).use{fileOut->
                val out=DataOutputStream(BufferedOutputStream(fileOut))
                out.writeInt(magic);writeBlock(out,secret,id,0,header,header.size)
                var index=1L
                context.contentResolver.openInputStream(item.uri)?.use{source->
                    val buffer=ByteArray(blockSize)
                    try{
                        while(true){
                            currentCoroutineContext().ensureActive()
                            val n=source.read(buffer)
                            if(n<0)break
                            if(n==0)continue
                            total+=n
                            require(total<=limit){"Media exceeds vault size limit; original is kept"}
                            originalDigest.update(buffer,0,n)
                            writeBlock(out,secret,id,index++,buffer,n)
                        }
                    }finally{buffer.fill(0)}
                }?:error("Unable to open original image")
                check(total>0){"Empty image"}
                writeBlock(out,secret,id,index,ByteArray(0),0)
                out.flush();fileOut.fd.sync()
            }
            val verifiedDigest=MessageDigest.getInstance("SHA-256")
            val sink=object:OutputStream(){
                override fun write(b:Int){verifiedDigest.update(b.toByte())}
                override fun write(b:ByteArray,off:Int,len:Int){verifiedDigest.update(b,off,len)}
            }
            val verified=decode(temp,id,sink)
            check(verified.name==name&&verified.mime==mime&&MessageDigest.isEqual(originalDigest.digest(),verifiedDigest.digest())){"Encrypted media verification failed; original is kept"}
            currentCoroutineContext().ensureActive()
            check(temp.renameTo(file(id))){"Could not commit encrypted image"}
            id
        }finally{header.fill(0);temp.delete()}
    }
    suspend fun read(id:String):VaultPhoto=withContext(Dispatchers.IO){
        require(!isVideo(id)){"Use secure video streaming"}
        val output=ByteArrayOutputStream()
        val meta=decode(file(id),id,output)
        VaultPhoto(meta.name,meta.mime,output.toByteArray())
    }
    suspend fun name(id:String):String=withContext(Dispatchers.IO){
        val source=file(id)
        DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val bytes=readBlock(input,key(),id,0)
                try{return@withContext metadata(bytes).name}finally{bytes.fill(0)}
            }
        }
        val sink=object:OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}}
        decode(source,id,sink).name
    }
    suspend fun isVideo(id:String):Boolean=withContext(Dispatchers.IO){
        DataInputStream(BufferedInputStream(FileInputStream(file(id)))).use{input->
            if(input.readInt()!=magic)return@withContext false
            val bytes=readBlock(input,key(),id,0)
            try{metadata(bytes).mime.startsWith("video/")}finally{bytes.fill(0)}
        }
    }
    private data class Record(val fileOffset:Long,val plainOffset:Long,val length:Int,val index:Long)
    suspend fun openVideo(id:String):MediaDataSource=withContext(Dispatchers.IO){
        val input=RandomAccessFile(file(id),"r")
        val secret=key()
        try{
            require(input.readInt()==magic){"Invalid video format"}
            val header=readBlock(input,secret,id,0)
            val meta=try{metadata(header)}finally{header.fill(0)}
            require(meta.mime.startsWith("video/")){"Not a video"}
            val records=mutableListOf<Record>()
            var total=0L;var index=1L
            while(true){
                currentCoroutineContext().ensureActive()
                val offset=input.filePointer
                val encryptedSize=input.readInt()
                require(encryptedSize in 16..(blockSize+16)){"Invalid record size"}
                val len=encryptedSize-16
                if(len==0){
                    input.seek(offset)
                    val marker=readBlock(input,secret,id,index)
                    check(marker.isEmpty()&&input.filePointer==input.length()&&total>0){"Incomplete video"}
                    break
                }
                require(total+len<=maxBytes&&input.filePointer+12L+encryptedSize<=input.length()){"Invalid video size"}
                records.add(Record(offset,total,len,index++))
                total+=len;input.seek(input.filePointer+12L+encryptedSize)
            }
            val size=total
            object:MediaDataSource(){
                private var cachedIndex=-1
                private var cached=ByteArray(0)
                private var closed=false
                @Synchronized override fun getSize():Long=if(closed)-1L else size
                @Synchronized override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
                    if(closed)throw IOException("Private video closed")
                    if(position<0||position>=this.getSize())return -1
                    if(size==0)return 0
                    var pos=position;var written=0
                    try{
                        while(written<size&&pos<this.getSize()){
                            var lo=0;var hi=records.lastIndex
                            while(lo<hi){val mid=(lo+hi+1)/2;if(records[mid].plainOffset<=pos)lo=mid else hi=mid-1}
                            val record=records[lo]
                            if(cachedIndex!=lo){
                                cached.fill(0);cached=ByteArray(0);cachedIndex=-1
                                input.seek(record.fileOffset)
                                cached=readBlock(input,secret,id,record.index)
                                check(cached.size==record.length){"Modified video block"}
                                cachedIndex=lo
                            }
                            val start=(pos-record.plainOffset).toInt()
                            val n=minOf(size-written,cached.size-start)
                            if(n<=0)throw IOException("Invalid video position")
                            cached.copyInto(buffer,offset+written,start,start+n)
                            pos+=n;written+=n
                        }
                    }catch(e:Exception){throw IOException("Private video authentication or integrity check failed",e)}
                    return written
                }
                @Synchronized override fun close(){if(!closed){closed=true;cached.fill(0);cached=ByteArray(0);input.close()}}
            }
        }catch(e:Exception){input.close();throw e}
    }
    suspend fun export(id:String)=withContext(Dispatchers.IO){
        val source=file(id)
        val meta=DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val bytes=readBlock(input,key(),id,0);try{metadata(bytes)}finally{bytes.fill(0)}
            }else null
        }?:decode(source,id,object:OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}})
        val values=ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,meta.name.substringAfterLast('/').substringAfterLast('\\'))
            put(MediaStore.Images.Media.MIME_TYPE,meta.mime);put(MediaStore.Images.Media.RELATIVE_PATH,if(meta.mime.startsWith("video/"))"Movies/Gallery" else "Pictures/Gallery");put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val resolver=context.contentResolver
        val collection=if(meta.mime.startsWith("video/"))MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri=resolver.insert(collection,values)?:error("Unable to create image")
        try{
            resolver.openOutputStream(uri)?.use{decode(source,id,it)}?:error("Unable to write image")
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)>0){"Could not publish exported image"}
        }catch(e:Exception){resolver.delete(uri,null,null);throw e}
    }
    suspend fun delete(id:String)=withContext(Dispatchers.IO){require(file(id).delete()){"Unable to delete encrypted image"}}
}

@Composable fun VaultScreen(
    vault:EncryptedVault,media:List<MediaItem>,onNotice:(String)->Unit,onExport:()->Unit,
    onImport:(List<MediaItem>,Boolean)->Unit,refresh:Int,transferBusy:Boolean,onReauthenticate:()->Unit
){
    var ids by remember(refresh){mutableStateOf(vault.ids())}
    var choosing by remember{mutableStateOf(false)}
    var chosen by remember{mutableStateOf<Set<String>>(emptySet())}
    var viewing by remember{mutableStateOf("")}
    var deleting by remember{mutableStateOf("")}
    var exporting by remember{mutableStateOf(false)}
    var photo by remember{mutableStateOf<Bitmap?>(null)}
    var videoSource by remember{mutableStateOf<MediaDataSource?>(null)}
    var title by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val secure=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn)
    fun report(e:Exception){failure=e.localizedMessage?:"Vault operation failed. Unlock again if authentication expired.";onNotice(failure)}
    LaunchedEffect(viewing){
        videoSource?.close();videoSource=null;photo=null;title="";failure=""
        if(viewing.isNotBlank())try{
            if(vault.isVideo(viewing)){title=vault.name(viewing);videoSource=vault.openVideo(viewing);return@LaunchedEffect}
            val p=vault.read(viewing)
            try{
                title=p.name
                photo=withContext(Dispatchers.Default){
                    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,bounds)
                    var sample=1
                    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2
                    BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})?:error("Unable to decode image preview")
                }
            }finally{p.bytes.fill(0)}
        }catch(e:CancellationException){throw e}catch(e:Exception){report(e)}
    }
    DisposableEffect(Unit){onDispose{runCatching{videoSource?.close()}}}
    Column(Modifier.fillMaxSize().galleryEntrance().padding(8.dp)){
        Text("Private Vault",style=MaterialTheme.typography.headlineSmall)
        Text("Encrypted on this device • AES-256-GCM",style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(vertical=4.dp))
        Text("Copy keeps the original. Move encrypts and verifies media before Android asks to permanently remove the public original. Keep a separate backup; uninstalling Gallery can destroy the vault key. Images up to 64 MB; videos up to 4 GB.",style=MaterialTheme.typography.bodySmall,modifier=Modifier.padding(vertical=8.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button({choosing=true;chosen=emptySet()},enabled=!busy&&!transferBusy){Text("Add media")}
            OutlinedButton(onReauthenticate,enabled=!busy&&!transferBusy){Text("Unlock again")}
        }
        if(busy||transferBusy){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Working with encrypted storage…",style=MaterialTheme.typography.bodySmall)}
        if(failure.isNotBlank())Text(failure,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        if(ids.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){Text("No private media yet")}
        else LazyColumn(Modifier.weight(1f)){
            items(ids,key={it}){id->
                var name by remember(id,refresh){mutableStateOf("Encrypted media")}
                LaunchedEffect(id,refresh){try{name=vault.name(id)}catch(e:CancellationException){throw e}catch(_:Exception){}}
                ListItem(headlineContent={Text(name,maxLines=1)},trailingContent={Row{
                    TextButton({viewing=id},enabled=!busy&&!transferBusy){Text("View")}
                    TextButton({deleting=id},enabled=!busy&&!transferBusy){Text("Delete")}
                }})
            }
        }
    }
    if(choosing)AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={choosing=false},properties=secure,title={Text("Select photos & videos")},text={
        Column{
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(chosen.size.toString()+" / "+media.size+" selected",Modifier.weight(1f))
                TextButton({chosen=if(chosen.size==media.size)emptySet()else media.map{it.key}.toSet()}){Text("Select all")}
            }
            if(media.isEmpty())Text("No accessible media. Check Gallery's media permission.")
            else LazyVerticalGrid(columns=GridCells.Fixed(3),modifier=Modifier.height(330.dp),verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                items(media,key={it.key}){item->
                    val selected=item.key in chosen
                    val interaction=remember{MutableInteractionSource()}
                    Card(onClick={chosen=if(selected)chosen-item.key else chosen+item.key},modifier=Modifier.galleryPress(interaction),interactionSource=interaction){
                        Box{
                            MediaThumbnail(item,Modifier.fillMaxWidth().aspectRatio(1f))
                            Checkbox(selected,{v->chosen=if(v)chosen+item.key else chosen-item.key},modifier=Modifier.align(Alignment.TopEnd))
                        }
                        Text(item.name,maxLines=1,style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(4.dp))
                    }
                }
            }
            Text("Only media that Android permits Gallery to access are listed.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(enabled=chosen.isNotEmpty(),onClick={val batch=media.filter{it.key in chosen};choosing=false;onImport(batch,true)}){Text("Move to Vault")}},dismissButton={Row{TextButton(enabled=chosen.isNotEmpty(),onClick={val batch=media.filter{it.key in chosen};choosing=false;onImport(batch,false)}){Text("Copy")};TextButton({choosing=false}){Text("Cancel")}}})
    if(viewing.isNotBlank())AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={viewing="";photo=null},properties=secure,title={Text(title.ifBlank{"Encrypted media"})},text={
        val bitmap=photo
        val video=videoSource
        if(video!=null)GalleryVideoPlayer(source=video,modifier=Modifier.fillMaxWidth().height(320.dp))
        else if(bitmap!=null)Image(bitmap.asImageBitmap(),title,Modifier.fillMaxWidth().heightIn(max=360.dp),contentScale=ContentScale.Fit)
        else Text(failure.ifBlank{"Decrypting media…"})
    },confirmButton={TextButton(enabled=!busy&&(photo!=null||videoSource!=null),onClick={exporting=true}){Text("Export copy")}},dismissButton={TextButton({viewing="";photo=null}){Text("Close")}})
    if(exporting)AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={exporting=false},properties=secure,title={Text("Export public copy?")},text={Text("The exported media will be visible outside Private Vault. The encrypted copy stays protected.")},confirmButton={TextButton({
        val id=viewing;exporting=false;busy=true
        scope.launch{try{vault.export(id);onExport();onNotice("Public copy exported")}catch(e:CancellationException){throw e}catch(e:Exception){report(e)}finally{busy=false}}
    }){Text("Export")}},dismissButton={TextButton({exporting=false}){Text("Cancel")}})
    if(deleting.isNotBlank())AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={deleting=""},properties=secure,title={Text("Permanently delete encrypted media?")},text={Text("This cannot be undone. Public copies, if any, are not affected.")},confirmButton={TextButton({val id=deleting;deleting="";scope.launch{try{vault.delete(id);ids=vault.ids()}catch(e:CancellationException){throw e}catch(e:Exception){report(e)}}}){Text("Delete")}},dismissButton={TextButton({deleting=""}){Text("Cancel")}})
}
